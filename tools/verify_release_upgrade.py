#!/usr/bin/env python3
"""Offline emulator-only upgrade/data check. Requires a disposable rooted emulator."""
import argparse
import base64
import concurrent.futures
import hashlib
import json
import os
import pathlib
import re
import statistics
import subprocess
import time
import traceback
import xml.etree.ElementTree as ET

PKG = 'com.addy37.crazyshitunofficial'
DATA = '/data/user/0/' + PKG
COLLECTION_ID = '090a7831-c13c-4512-b716-c105c596d052'


def adb(*args):
    return subprocess.check_output(['adb', *map(str, args)], text=True, timeout=120)


def shell(*args):
    return adb('shell', *args)


def root_transport():
    for attempt in range(3):
        try:
            adb('wait-for-device')
            adb('root')
            adb('wait-for-device')
            assert shell('id').startswith('uid=0'), 'Disposable rooted emulator required'
            return
        except (subprocess.CalledProcessError, subprocess.TimeoutExpired):
            if attempt == 2:
                raise
            time.sleep(5)


def capture_failure(output):
    checks = {'adb-devices.txt': ('devices', '-l'), 'logcat-failure.txt': ('logcat', '-d', '-v', 'threadtime'),
              'last-anr.txt': ('shell', 'dumpsys', 'activity', 'lastanr')}
    def capture(check):
        name, command = check
        try:
            report = subprocess.run(['adb', *command], text=True, stdout=subprocess.PIPE,
                                    stderr=subprocess.STDOUT, timeout=15, check=False).stdout
        except subprocess.TimeoutExpired:
            report = 'ADB diagnostics timed out.'
        (output / name).write_text(report)
    with concurrent.futures.ThreadPoolExecutor(max_workers=len(checks)) as pool:
        list(pool.map(capture, checks.items()))
    try:
        traces = shell('ls', '-1t', '/data/anr').splitlines()
        if traces and re.fullmatch(r'anr_[\w.-]+', traces[0]):
            (output / 'anr-trace.txt').write_text(shell('cat', f'/data/anr/{traces[0]}'))
    except (subprocess.CalledProcessError, subprocess.TimeoutExpired):
        pass


def smart_cache_fixtures():
    session = 'release-gate-cache'
    key = 'creator-gallery:release-gate-cache'
    url = 'https://example.invalid/release-cache.jpg'
    art = pathlib.Path('app/src/test/resources/social-media/orientation-6.jpg').read_bytes()
    name = hashlib.sha256(f'v1\nimage\n{url}'.encode()).hexdigest()
    task = {'key': key, 'session': session, 'title': 'Release gate cached creator', 'query': 'fixture',
            'status': 'Ready', 'items': 1, 'ready': 1, 'total': 1, 'pinned': True,
            'paginationFinished': True, 'thumbnailOffset': 1}
    index = {'title': task['title'], 'query': key, 'album': 'https://example.invalid/release-cache',
             'page': 1, 'end': True, 'cursor': {},
             'items': [{'kind': 'image', 'name': 'Release gate cached item', 'url': url}]}
    return {'shared_prefs/gallery_index_queue_v1.xml': prefs(**{key: json.dumps(task)}),
            f'no_backup/prepared_gallery_indexes/{session}.json': json.dumps(index).encode(),
            f'no_backup/prepared_gallery_thumbnails/{name}.jpg': art,
            f'no_backup/prepared_gallery_thumbnails/{name}-768.jpg': art}


def prefs(**values):
    root = ET.Element('map')
    for name, value in values.items():
        if isinstance(value, bool): ET.SubElement(root, 'boolean', name=name, value=str(value).lower())
        elif isinstance(value, int): ET.SubElement(root, 'long', name=name, value=str(value))
        elif isinstance(value, set):
            node = ET.SubElement(root, 'set', name=name)
            for item in sorted(value): ET.SubElement(node, 'string').text = item
        else: ET.SubElement(root, 'string', name=name).text = value
    return ET.tostring(root, encoding='utf-8', xml_declaration=True)


def tap_node(node):
    left, top, right, bottom = map(int, re.findall(r'\d+', node.get('bounds')))
    shell('input', 'tap', str((left + right) // 2), str((top + bottom) // 2))


def resumed_activity():
    return '\n'.join(line for line in shell('dumpsys', 'activity', 'activities').splitlines()
                     if 'ResumedActivity' in line)

def start_launcher():
    launch = shell('am', 'start', '-W', '-a', 'android.intent.action.MAIN',
                   '-c', 'android.intent.category.LAUNCHER',
                   '-n', PKG + '/com.webapp.crazyshit.SplashActivity')
    assert 'Status: ok' in launch, launch


def ui_dump():
    path = '/sdcard/zc-upgrade-ui.xml'
    for _ in range(4):
        shell('rm', '-f', path)
        dump_status = shell('uiautomator', 'dump', path)
        try:
            return shell('cat', path)
        except subprocess.CalledProcessError:
            print(dump_status, flush=True)
            time.sleep(2)
    raise AssertionError('UIAutomator never returned a focused accessibility window')


def interface_style_value():
    state = ET.fromstring(shell('cat', DATA + '/shared_prefs/app_prefs.xml'))
    return next((node.text for node in state if node.get('name') == 'appearance_interface_style'), None)


def nodes_matching(root, value):
    return [node for node in root.iter('node') if node.get('text') == value
            or node.get('content-desc') == value]


def selected_control(root, value):
    def visit(node, selected=False):
        selected = selected or node.get('selected') == 'true' or node.get('checked') == 'true'
        if selected and (node.get('text') == value or node.get('content-desc') == value):
            return True
        return any(visit(child, selected) for child in node)
    return visit(root)


def visible_node(value):
    for _ in range(4):
        root = ET.fromstring(ui_dump())
        matches = nodes_matching(root, value)
        if matches:
            return matches[0]
        time.sleep(1)
    raise AssertionError(f'Expected visible control: {value}')


def bottom_tab_node(value):
    screen = shell('wm', 'size').splitlines()[0]
    height = int(re.search(r'(\d+)x(\d+)', screen).group(2))
    for _ in range(4):
        root = ET.fromstring(ui_dump())
        for node in nodes_matching(root, value):
            bounds = list(map(int, re.findall(r'\d+', node.get('bounds', ''))))
            if len(bounds) == 4 and (bounds[1] + bounds[3]) // 2 > height * .70:
                return node
        time.sleep(1)
    raise AssertionError(f'Bottom tab missing: {value}')


def interface_style_node(label):
    for _ in range(7):
        root = ET.fromstring(ui_dump())
        heading = nodes_matching(root, 'Interface style')
        matches = nodes_matching(root, label)
        if matches:
            return root, matches[0]
        width, height = map(int, re.search(r'(\d+)x(\d+)', shell('wm', 'size').splitlines()[-1]).groups())
        if not heading:
            shell('input', 'swipe', str(width // 2), str(height * 4 // 5),
                  str(width // 2), str(height * 2 // 5), '440')
        else:
            _, _, _, bottom = map(int, re.findall(r'\d+', heading[0].get('bounds')))
            if height - bottom < height // 6:
                shell('input', 'swipe', str(width // 2), str(height * 4 // 5),
                      str(width // 2), str(height * 3 // 5), '380')
            else:
                y = min(height - 100, bottom + 95)
                start, end = ((width * 4 // 5, width // 5) if label == 'Material 3'
                              else (width // 5, width * 4 // 5))
                shell('input', 'swipe', str(start), str(y), str(end), str(y), '300')
        time.sleep(.5)
    raise AssertionError(f'Interface style option inaccessible: {label}')


def appearance_choice(label):
    width, height = map(int, re.search(r'(\d+)x(\d+)', shell('wm', 'size').splitlines()[-1]).groups())
    for _ in range(5):
        root = ET.fromstring(ui_dump())
        options = nodes_matching(root, label)
        if options:
            return options[0]
        shell('input', 'swipe', str(width // 2), str(height * 4 // 5),
              str(width // 2), str(height * 2 // 5), '440')
    raise AssertionError(f'Appearance option inaccessible: {label}')


def branded_titles_value():
    state = ET.fromstring(shell('cat', DATA + '/shared_prefs/app_prefs.xml'))
    return any(node.get('name') == 'appearance_branded_titles' and node.get('value') == 'true'
               for node in state)


def appearance_fonts():
    state = ET.fromstring(shell('cat', DATA + '/shared_prefs/app_prefs.xml'))
    names = ('appearance_heading_font', 'appearance_app_font')
    return {node.get('name'): node.text for node in state if node.get('name') in names}


def verify_interface_styles(output):
    # The stable fixture has no style preference. Upgrading must keep the 9.0 look
    # by default, and Appearance must persist every choice through a cold start.
    assert interface_style_value() is None, 'Legacy install gained an unexpected style preference'
    assert not appearance_fonts(), 'Legacy install gained unexpected font preferences'
    evidence = {'legacy_default_without_pref': True, 'applied_and_restarted': []}
    initial = shell('am', 'start', '-W', '-n', PKG + '/com.webapp.crazyshit.AppearanceActivity')
    assert 'Status: ok' in initial, initial
    root, _ = interface_style_node('ZEROCHILL')
    assert selected_control(root, 'ZEROCHILL'), 'Legacy style is not selected'
    shell('input', 'keyevent', 'KEYCODE_BACK')
    for label, saved in [('Classic', 'CLASSIC'), ('Material 3', 'MATERIAL_3'),
                         ('ZEROCHILL', 'ZEROCHILL')]:
        launch = shell('am', 'start', '-W', '-n', PKG + '/com.webapp.crazyshit.AppearanceActivity')
        assert 'Status: ok' in launch, launch
        visible_node('Appearance')
        _, option = interface_style_node(label)
        tap_node(option)
        if saved == 'MATERIAL_3':
            tap_node(appearance_choice('ZEROCHILL titles'))
            tap_node(appearance_choice('Heading font'))
            tap_node(visible_node('Road Rage'))
            tap_node(appearance_choice('App font'))
            tap_node(visible_node('Geist'))
        tap_node(visible_node('Apply'))
        for _ in range(8):
            if interface_style_value() == saved:
                break
            time.sleep(.5)
        assert interface_style_value() == saved, f'{label} was not saved by Appearance'
        shell('input', 'keyevent', 'KEYCODE_BACK')
        for _ in range(8):
            if 'NativeMainActivity' in resumed_activity():
                break
            time.sleep(.5)
        assert 'NativeMainActivity' in resumed_activity(), 'Appearance did not return to the warm host'
        assert_interface_tabs(label)

        shell('am', 'force-stop', PKG)
        launch = shell('am', 'start', '-W', '-n', PKG + '/com.webapp.crazyshit.NativeMainActivity')
        assert 'Status: ok' in launch, launch
        assert interface_style_value() == saved, f'{label} did not survive restart'
        if saved == 'MATERIAL_3':
            assert branded_titles_value(), 'ZEROCHILL titles did not survive restart with Material 3'
            evidence['material_with_zerochill_titles_restarted'] = True
            fonts = appearance_fonts()
            assert fonts == {'appearance_heading_font': 'ROAD_RAGE', 'appearance_app_font': 'GEIST'}, fonts
            evidence['appearance_fonts_restarted'] = fonts
        trace_interface_tabs(output, saved, label)
        evidence['applied_and_restarted'].append(saved)
    (output / 'interface-styles.json').write_text(json.dumps(evidence, indent=2) + '\n')


def assert_interface_tabs(label):
    for tab in ('Shows', 'OnlyFap'):
        tap_node(bottom_tab_node(tab))
        for _ in range(5):
            root = ET.fromstring(ui_dump())
            if selected_control(root, tab):
                break
            time.sleep(.5)
        assert selected_control(root, tab), f'{tab} tab did not select under {label}'
        assert 'NativeMainActivity' in resumed_activity(), f'{tab} left main activity'


def trace_interface_tabs(output, style, label):
    # Use the toolkit's bounded frame/scheduling configuration on the offline signed APK.
    name = style.lower().replace('_', '-')
    return toolkit_trace(output, f'interface-{name}', lambda: assert_interface_tabs(label))


def toolkit_trace(output, name, journey):
    trace_path = f'/data/misc/perfetto-traces/zc-{name}.pftrace'
    config = pathlib.Path('tools/developer-toolkit/perfetto/shows.pbtxt').read_text()
    config = config.replace(PKG + '.dev.toolkit', PKG).replace('duration_ms: 90000', 'duration_ms: 45000')
    try:
        trace_process = subprocess.run(
            ['adb', 'shell', 'perfetto', '--background-wait', '--txt', '-c', '-', '-o', trace_path],
            input=config, text=True, capture_output=True, timeout=15, check=False)
    except subprocess.TimeoutExpired:
        print(f'Perfetto startup timed out for {name}', flush=True)
        return journey()
    pid = trace_process.stdout.strip()
    try:
        return journey()
    finally:
        if trace_process.returncode == 0 and pid.isdigit():
            try:
                shell('kill', '-TERM', pid)
                for _ in range(10):
                    if pid not in shell('ps', '-A', '-o', 'PID').split():
                        break
                    time.sleep(.25)
                adb('pull', trace_path, output / f'{name}.pftrace')
                shell('rm', '-f', trace_path)
            except (subprocess.CalledProcessError, subprocess.TimeoutExpired) as error:
                print(f'Perfetto capture unavailable for {name}: {error}', flush=True)
        else:
            print(f'Perfetto did not start for {name}: {trace_process.stderr}', flush=True)


def collection_fixture(prefs_map):
    # Older clients saved Erome media with only an album URL and media fragment.
    legacy = 'https://www.erome.com/a/Offline123#clip'
    cover = 'https://s1.erome.com/12/Offline123/clip.jpg'
    items = json.loads(prefs_map['items'])
    now = int(time.time() * 1000)
    items.insert(0, {'title': 'Offline Erome clip', 'url': legacy, 'savedAt': now + 1000,
                     'mediaFavorite': True, 'watchLater': False})
    # Only the provider URL survived the old save. Evidence must be found in other stores.
    for title, url, offset in [
            ('Saved video', 'https://fapello.com/video/week/12345/', 900),
            ('Bunkr', 'https://bunkr.cr/f/fictional-collection-video.mp4', 800),
            ('Unknown clip', 'https://bunkr.cr/f/fictional-separate-file.mp4', 700)]:
        items.append({'title': title, 'url': url, 'savedAt': now + offset,
                      'mediaFavorite': True, 'watchLater': False})
    items += [{'title': f'Offline item {index}', 'url': f'https://example.invalid/media/{index}',
               'savedAt': now - index - 1, 'mediaFavorite': True, 'watchLater': False}
              for index in range(995)]
    album = {'url': 'https://www.erome.com/a/Offline123', 'title': 'Offline sample album',
             'image': cover, 'savedAt': now - 2000}
    prefs_map.update(items=json.dumps(items), collections_v1=json.dumps([
        {'id': COLLECTION_ID, 'name': 'Release fixture collection',
         'urls': [item['url'] for item in items], 'albums': [album]}
    ]))
    prefs_map['collection_cover_' + COLLECTION_ID] = base64.b64encode(
        hashlib.sha256(album['url'].encode()).digest()).decode()


def collection_open_samples():
    elapsed = []
    for _ in range(3):
        shell('am', 'force-stop', PKG)
        launch = shell('am', 'start', '-W', '-n', PKG + '/com.webapp.crazyshit.FavoritesActivity',
                       '--es', 'collection_id', COLLECTION_ID)
        assert 'Status: ok' in launch, launch
        elapsed.append(int(re.search(r'TotalTime:\s*(\d+)', launch)[1]))
        assert 'FavoritesActivity' in resumed_activity(), launch
    return elapsed


def collection_candidate(output, before):
    after = toolkit_trace(output, 'collection-9-2', collection_open_samples)
    (output / 'collection-opening.json').write_text(json.dumps({
        'measurement': 'ActivityManager TotalTime in ms, includes process start, synthetic offline emulator',
        'members': 1001, 'stable_9_1_ms': before, 'candidate_9_2_ms': after,
        'stable_median_ms': statistics.median(before), 'candidate_median_ms': statistics.median(after),
    }, indent=2))
    visible_node('Release fixture collection section')
    assert any((node.get('text') or '') == 'Erome' or (node.get('content-desc') or '').startswith('Erome')
               for node in ET.fromstring(ui_dump()).iter('node')), 'Erome provider badge is missing'
    # In the default two-column layout UIAutomator sees the second row's buttons but
    # crops its captions. Use the normal grid control to fit both rows on this phone.
    tap_node(visible_node('Change grid columns'))
    for label in ('fixture-creator-2 · Gallery', 'Fixture Gallery · Album', 'Origin unknown'):
        for _ in range(8):
            grid = ET.fromstring(ui_dump())
            if any(node.get('text') == label or (node.get('content-desc') or '').endswith(', ' + label)
                   for node in grid.iter('node')):
                break
            time.sleep(1)
        else:
            (output / 'collection-grid.xml').write_text(ET.tostring(grid, encoding='unicode'))
            raise AssertionError(f'Missing legacy card detail: {label}')
    (output / 'collection-grid.png').write_bytes(subprocess.check_output(['adb', 'exec-out', 'screencap', '-p']))
    tap_node(visible_node('Options for Offline Erome clip'))
    # The existing sheet keeps sharing and library actions and adds the exact origin.
    for _ in range(3):
        dump = ET.fromstring(ui_dump())
        if any((node.get('text') or node.get('content-desc') or '').startswith('View Original Album')
               for node in dump.iter('node')):
            break
        width, height = map(int, re.search(r'(\d+)x(\d+)', shell('wm', 'size').splitlines()[-1]).groups())
        shell('input', 'swipe', str(width // 2), str(height * 4 // 5),
              str(width // 2), str(height // 2), '400')
    else:
        raise AssertionError('The upgraded legacy Erome clip has no original album action')
    (output / 'collection-menu.xml').write_text(ET.tostring(dump, encoding='unicode'))
    (output / 'collection-menu.png').write_bytes(subprocess.check_output(['adb', 'exec-out', 'screencap', '-p']))
    maestro = os.environ.get('MAESTRO', '')
    if maestro and pathlib.Path(maestro).is_file():
        flow = output / 'collection-maestro.yaml'
        flow.write_text(f'appId: {PKG}\n---\n- assertVisible: "View Original Album.*"\n')
        try:
            result = subprocess.run([maestro, 'test', '--format', 'junit', '--output',
                                     str(output / 'collection-maestro.xml'), str(flow)], text=True,
                                    stdout=subprocess.PIPE, stderr=subprocess.STDOUT, timeout=90, check=False)
            (output / 'collection-maestro.txt').write_text(result.stdout)
        except subprocess.TimeoutExpired:
            (output / 'collection-maestro.txt').write_text('Maestro timed out. UIAutomator evidence was captured.')
    shell('input', 'keyevent', 'KEYCODE_BACK')
    tap_node(visible_node('Options for Saved video'))
    fapello_action = visible_node('View Creator Gallery\nfixture-creator-2')
    assert not nodes_matching(ET.fromstring(ui_dump()), 'Open Original Source')
    (output / 'collection-fapello-menu.png').write_bytes(
        subprocess.check_output(['adb', 'exec-out', 'screencap', '-p']))
    tap_node(fapello_action)
    for _ in range(5):
        if 'OnlyFapGalleryActivity' in resumed_activity():
            break
        time.sleep(.4)
    else:
        raise AssertionError('Fapello origin did not open the native creator gallery')
    shell('input', 'keyevent', 'KEYCODE_BACK')
    tap_node(visible_node('Options for Bunkr'))
    visible_node('View Creator Gallery\nFixture Gallery')
    visible_node('View Original Album')
    assert not nodes_matching(ET.fromstring(ui_dump()), 'Open Original Source')
    (output / 'collection-bunkr-menu.png').write_bytes(
        subprocess.check_output(['adb', 'exec-out', 'screencap', '-p']))
    shell('input', 'keyevent', 'KEYCODE_BACK')

    tap_node(visible_node('Options for Unknown clip'))
    visible_node('Bunkr · No verified creator or album')
    visible_node('Open Original Source')
    assert not any((node.get('content-desc') or '').startswith(('View Creator Gallery', 'View Original Album'))
                   for node in ET.fromstring(ui_dump()).iter('node'))
    (output / 'collection-unknown.png').write_bytes(subprocess.check_output(['adb', 'exec-out', 'screencap', '-p']))
    shell('input', 'keyevent', 'KEYCODE_BACK')


def seed_upgrade_files(fixtures, temporary, uid, include_smart_cache):
    for relative, data in fixtures.items():
        temporary.write_bytes(data)
        destination = DATA + '/' + relative
        shell('mkdir', '-p', str(pathlib.PurePosixPath(destination).parent))
        adb('push', temporary, destination)
        shell('chown', uid + ':' + uid, destination)
        shell('chmod', '600', destination)
    shell('chown', '-R', uid + ':' + uid, DATA + '/shared_prefs', DATA + '/files')
    shell('restorecon', '-RF', DATA)
    # A second install can have a new SELinux category. Use this install's label.
    app_label = shell('ls', '-dZ', DATA).split()[0]
    assert app_label.startswith('u:object_r:app_data_file:'), app_label
    shell('chcon', '-R', app_label, DATA + '/shared_prefs', DATA + '/files')
    if include_smart_cache:
        shell('chown', '-R', uid + ':' + uid, DATA + '/no_backup')
        shell('chcon', '-R', app_label, DATA + '/no_backup')
    return app_label


def recovery_entry(output):
    """Exercise the production entry points offline, without sending a reset request."""
    visible_node('Forgot password?')
    maestro = os.environ.get('MAESTRO', '')
    if maestro and pathlib.Path(maestro).is_file():
        flow = output / 'recovery-maestro.yaml'
        flow.write_text(f'appId: {PKG}\n---\n- tapOn: "Forgot password.*"\n- assertVisible: "SEND RESET LINK"\n')
        try:
            result = subprocess.run([maestro, 'test', '--format', 'junit', '--output',
                                     str(output / 'recovery-maestro.xml'), str(flow)], text=True,
                                    stdout=subprocess.PIPE, stderr=subprocess.STDOUT, timeout=90, check=False)
            (output / 'recovery-maestro.txt').write_text(result.stdout)
        except subprocess.TimeoutExpired:
            (output / 'recovery-maestro.txt').write_text('Maestro timed out.')
    if not nodes_matching(ET.fromstring(ui_dump()), 'SEND RESET LINK'):
        tap_node(visible_node('Forgot password?'))
    visible_node('SEND RESET LINK')
    (output / 'recovery-request.png').write_bytes(subprocess.check_output(['adb', 'exec-out', 'screencap', '-p']))
    # A warm callback without credentials must fail closed, even on the real signed APK.
    shell('am', 'start', '-W', '-a', 'android.intent.action.VIEW', '-d',
          'com.addy37.zerochill://auth/confirmed?type=recovery', '-p', PKG)
    visible_node('Link unavailable')
    visible_node('REQUEST A NEW LINK')
    (output / 'recovery-invalid.png').write_bytes(subprocess.check_output(['adb', 'exec-out', 'screencap', '-p']))


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--previous', required=True)
    parser.add_argument('--candidate', required=True)
    parser.add_argument('--output', type=pathlib.Path, required=True)
    parser.add_argument('--version', default='7.0.5')
    parser.add_argument('--code', type=int, default=7000005)
    parser.add_argument('--earlier-code', type=int)
    parser.add_argument('--check-launcher', action='store_true')
    parser.add_argument('--disable-emulator-launcher', action='store_true')
    parser.add_argument('--smart-cache-fixture', action='store_true')
    parser.add_argument('--shittok-beta-fixture', action='store_true')
    parser.add_argument('--interface-styles', action='store_true')
    parser.add_argument('--collection-origins', action='store_true')
    parser.add_argument('--recovery-entry', action='store_true')
    args = parser.parse_args()
    args.output.mkdir(parents=True, exist_ok=True)
    try:
        verify(args)
    except Exception:
        (args.output / 'failure.txt').write_text(traceback.format_exc())
        capture_failure(args.output)
        raise


def verify(args):
    root_transport()
    if args.disable_emulator_launcher:
        launcher = 'com.google.android.apps.nexuslauncher'
        if f'package:{launcher}' in shell('pm', 'list', 'packages', launcher).splitlines():
            shell('am', 'force-stop', launcher)
            shell('pm', 'disable-user', '--user', '0', launcher)
    # Keep both production APKs offline. No test account, feedback, or push registration traffic.
    shell('cmd', 'connectivity', 'airplane-mode', 'enable')
    shell('svc', 'wifi', 'disable'); shell('svc', 'data', 'disable')
    adb('install', args.previous)
    uid = shell('stat', '-c', '%u', DATA).strip()
    before = shell('dumpsys', 'package', PKG)
    if args.earlier_code is not None:
        assert f'versionCode={args.earlier_code} ' in before, 'Wrong previous APK'
    time.sleep(1.1)  # PackageManager's freshness tolerance must not hide the upgrade.
    first_install = re.search(r'firstInstallTime=(.*)', before)[1].strip()
    media = pathlib.Path('app/src/test/resources/shittok-orientation/portrait.mp4').read_bytes()
    local_media = DATA + '/files/release-gate-existing.mp4'
    saved_url = 'https://example.invalid/release-gate'
    saved_prefs = {'items': json.dumps([{'title':'Release gate saved video',
        'url':saved_url, 'savedAt':int(time.time()*1000), 'mediaFavorite':True,'watchLater':True}])}
    if args.earlier_code is not None and args.earlier_code >= 7005085:
        saved_prefs['collections_v1'] = json.dumps([{'id':COLLECTION_ID,
            'name':'Release fixture collection', 'urls':[saved_url]}])
    if args.collection_origins:
        collection_fixture(saved_prefs)
    fixtures = {
        'files/release-gate-existing.mp4': media,
        'shared_prefs/native_video_downloads.xml': prefs(ids={'-446'}, **{'entry_-446': json.dumps({
            'id':-446, 'title':'Release gate existing download',
            'page':'https://example.invalid/release-download', 'media':'https://example.invalid/clip.mp4',
            'mime':'video/mp4', 'created':int(time.time()*1000), 'status':8,
            'downloaded':len(media), 'total':len(media), 'local':'file://' + local_media, 'reason':0})}),
        'shared_prefs/app_prefs.xml': prefs(startup_wizard_v1_complete=True,
            access_notice_2_8_3_accepted=True, release_gate_marker='keep-7.0.4',
            minimize_on_back=False, swipe_down_minimize=False),
        'shared_prefs/watch_later.xml': prefs(**saved_prefs),
        'shared_prefs/playback_history.xml': prefs(items=json.dumps([{'title':'Release gate history',
            'pageUrl':'https://example.invalid/release-history', 'positionMs':34000,
            'durationMs':90000,'lastWatched':int(time.time()*1000)}])),
        'files/release-gate-backup.json': b'{"release_gate":"existing-backup-preserved"}\n',
    }
    if args.smart_cache_fixture:
        fixtures.update(smart_cache_fixtures())
        fixtures['shared_prefs/creator_favorites.xml'] = prefs(creators={'release fixture creator'})
    if args.collection_origins:
        fixtures['shared_prefs/playback_history.xml'] = prefs(items=json.dumps([
            {'title':'Release gate history', 'pageUrl':'https://example.invalid/release-history',
             'positionMs':34000, 'durationMs':90000, 'lastWatched':int(time.time()*1000)},
            {'title':'Saved video', 'pageUrl':'https://fapello.com/video/week/12345/',
             'posterUrl':'https://cdn.fapello.com/content/f/c/fixture-creator-2/100000/fixture-creator-2_12345_300px.jpg',
             'positionMs':6000, 'durationMs':90000, 'lastWatched':int(time.time()*1000)}]))
        query = 'Fixture Gallery'
        identity = query.lower() + '\n\n' + query.lower() + '\n'
        key = 'creator-gallery:v3:' + hashlib.sha256(identity.encode()).hexdigest()[:24]
        fixtures['no_backup/prepared_gallery_indexes/collection-legacy.json'] = json.dumps({
            'title': query, 'query': key, 'cursor': {'query': query}, 'page': 1, 'end': True,
            'items': [{'kind': 'media', 'name': 'Saved video',
                       'url': 'https://bunkr.cr/f/fictional-collection-video.mp4',
                       'sourcePageUrl': 'https://bunkr.cr/a/FixtureBunkr001'}]}).encode()
    if args.check_launcher:
        dock_notes = args.code >= 8039039
        migration_seen = (args.version == '7.6.0' and args.earlier_code == 7005100
                          or dock_notes and args.earlier_code >= 8000000)
        migration_marker = {'zerochill_7_account_migration_notice_seen': True} if migration_seen else {}
        fixtures['shared_prefs/app_prefs.xml'] = prefs(
            access_notice_2_8_3_accepted=True, release_gate_marker='keep-7.0.4',
            appearance_accent='PURPLE', content_preference='trans_men',
            xmegadrive_access_setup_v1_repair_handled=True,
            remember_video_position=True, player_auto_pip=False,
            new_video_notifications_enabled=False, minimize_on_back=False,
            swipe_down_minimize=False, immersive_motion_enabled=False, **migration_marker)
        fixtures['shared_prefs/creator_favorites.xml'] = prefs(creators={'Release fixture creator'})
        fixtures['shared_prefs/shittok_blocked_creators.xml'] = prefs(
            creator_keys={'label:release fixture blocked creator'})
        fixtures['shared_prefs/whats_new_state.xml'] = prefs(
            acknowledged_version_code=args.earlier_code,
            first_install_time=0)
    if args.shittok_beta_fixture or args.interface_styles:
        app_preferences = ET.fromstring(fixtures['shared_prefs/app_prefs.xml'])
        if args.shittok_beta_fixture:
            ET.SubElement(app_preferences, 'int', name='shittok_chaos_mix', value='9')
            ET.SubElement(app_preferences, 'string', name='shittok_content_preference').text = 'following'
        if args.interface_styles and not args.check_launcher:
            ET.SubElement(app_preferences, 'string', name='appearance_accent').text = 'PURPLE'
            ET.SubElement(app_preferences, 'float', name='appearance_menu_tint', value='0.41')
            ET.SubElement(app_preferences, 'boolean', name='haptics_enabled', value='false')
            ET.SubElement(app_preferences, 'boolean', name='immersive_motion_enabled', value='false')
        fixtures['shared_prefs/app_prefs.xml'] = ET.tostring(app_preferences, encoding='utf-8', xml_declaration=True)
    temporary = args.output / 'fixture'
    app_label = seed_upgrade_files(fixtures, temporary, uid, args.smart_cache_fixture)
    # Representative existing download bytes in public storage, never a real user file.
    download = '/sdcard/Download/ZEROCHILL-release-gate-existing.bin'
    temporary.write_bytes(b'ZEROCHILL existing download verification\n')
    adb('push', temporary, download)
    expected_download = hashlib.sha256(temporary.read_bytes()).hexdigest()
    if args.collection_origins:
        collection_before = toolkit_trace(args.output, 'collection-9-1', collection_open_samples)
        shell('am', 'force-stop', PKG)
        (args.output / 'collection-baseline.json').write_text(json.dumps(collection_before))
        # Launching stable updates preferences and caches. Give the upgrade check
        # the same pre-launch fixture used for the timing run.
        assert app_label == seed_upgrade_files(fixtures, temporary, uid, args.smart_cache_fixture)
    adb('install', '-r', args.candidate)
    after = shell('dumpsys', 'package', PKG)
    assert re.search(r'firstInstallTime=(.*)', after)[1].strip() == first_install
    assert f'versionCode={args.code} ' in after and f'versionName={args.version}' in after
    assert shell('stat', '-c', '%u', DATA).strip() == uid, 'App UID changed'
    assert shell('ls', '-dZ', DATA).split()[0] == app_label, 'App data label changed'
    for relative, data in fixtures.items():
        actual = subprocess.check_output(['adb','exec-out','cat', DATA + '/' + relative])
        assert actual == data, f'Existing data changed during install: {relative}'
        assert shell('ls', '-dZ', DATA + '/' + relative).split()[0] == app_label, relative
    assert expected_download in shell('sha256sum', download)
    (args.output / 'install-evidence.json').write_text(json.dumps({
        'installed_update': True, 'first_install_preserved': True, 'uid_preserved': True,
        'seeded_bytes_preserved_before_launch': True,
    }, indent=2))
    if args.collection_origins:
        collection_candidate(args.output, collection_before)
    adb('logcat', '-c')
    shell('input', 'keyevent', 'KEYCODE_WAKEUP')
    shell('wm', 'dismiss-keyguard')
    if args.check_launcher:
        start_launcher()
    else:
        launch = shell('am', 'start', '-W', '-n', PKG + '/com.webapp.crazyshit.NativeMainActivity')
        assert 'Status: ok' in launch, launch
    time.sleep(3)
    if args.check_launcher:
        assert 'NativeMainActivity' in resumed_activity(), 'Upgrade unexpectedly left the main flow'
        dump = ui_dump()
        if args.version == '7.6.0' and args.earlier_code == 7005085:
            (args.output / 'account-migration-ui.xml').write_text(dump)
            nodes = list(ET.fromstring(dump).iter('node'))
            assert any(n.get('text') == 'Your ZEROCHILL ID needs a fresh start' for n in nodes)
            later = next(n for n in nodes if n.get('text') == 'Maybe later')
            tap_node(later)
            time.sleep(1)
            state = ET.fromstring(shell('cat', DATA + '/shared_prefs/app_prefs.xml'))
            assert any(n.get('name') == 'zerochill_7_account_migration_notice_seen'
                       and n.get('value') == 'true' for n in state)
            # A foreground visit shows only one optional notice. Verify the next launcher visit.
            shell('am', 'force-stop', PKG)
            start_launcher()
            time.sleep(3)
            assert 'NativeMainActivity' in resumed_activity(), 'Second launch left the main flow'
            dump = ui_dump()
        if dock_notes:
            (args.output / 'whats-new-dock.xml').write_text(dump)
            root = ET.fromstring(dump)
            assert not any(n.get('text') == 'What’s New' for n in root.iter('node')), 'Unexpected automatic sheet'
            invitation = next((n for n in root.iter('node') if 'What’s new' in n.get('text', '')), None)
            assert invitation is not None, 'Missing upgrade invitation in the Live Dock'
            tap_node(invitation)
            time.sleep(1)
            dump = ui_dump()
            (args.output / 'whats-new-ui.xml').write_text(dump)
            root = ET.fromstring(dump)
            assert any(n.get('text') == 'What’s New' for n in root.iter('node'))
            assert any(args.version in n.get('text', '') for n in root.iter('node'))
            assert any(n.get('text') == 'Try the tour' for n in root.iter('node'))
            acknowledge = next(n for n in root.iter('node') if n.get('content-desc') == 'Close What’s New')
        else:
            (args.output / 'whats-new-ui.xml').write_text(dump)
            root = ET.fromstring(dump)
            assert any(node.get('text') == 'What’s New' for node in root.iter('node'))
            expected_highlight = ("Smarter gallery caching, simpler Settings, better Spotlight filters and animated navigation." if args.version == '7.6.0'
                                  else 'Better previews. Smarter search.' if args.version == '7.5.1'
                                  else 'five independent feeds')
            assert any(expected_highlight in node.get('text', '') for node in root.iter('node'))
            for _ in range(5):
                acknowledge = next((node for node in root.iter('node')
                                    if node.get('text') == 'LET’S GO'), None)
                if acknowledge is not None:
                    break
                scroll = next(node for node in root.iter('node')
                              if node.get('class') == 'android.widget.ScrollView')
                left, top, right, bottom = map(int, re.findall(r'\d+', scroll.get('bounds')))
                center = (left + right) // 2
                shell('input', 'swipe', str(center), str(bottom - 40),
                      str(center), str(top + 60), '350')
                root = ET.fromstring(ui_dump())
            assert acknowledge is not None, 'Could not scroll to the acknowledgement button'
        tap_node(acknowledge)
        time.sleep(1)
        state = ET.fromstring(shell('cat', DATA + '/shared_prefs/whats_new_state.xml'))
        assert any(n.get('name') == 'acknowledged_version_code' and n.get('value') == str(args.code)
                   for n in state), 'Clicked popup did not acknowledge this release'
    assert shell('pidof', PKG).strip(), 'App exited at startup'
    if args.interface_styles:
        verify_interface_styles(args.output)
    (args.output / 'memory-start.txt').write_text(shell('dumpsys', 'meminfo', PKG))
    download_screen = PKG + '/com.webapp.crazyshit.DownloadedActivity'
    launch = shell('am', 'start', '-W', '-n', download_screen)
    assert 'Status: ok' in launch, launch
    for _ in range(4):
        ui = ui_dump()
        (args.output / 'downloads-ui.xml').write_text(ui)
        root = ET.fromstring(ui)
        actions = [node for node in root.iter('node') if node.get('content-desc') ==
                   'Download options for Release gate existing download']
        if actions:
            break
        time.sleep(2)
    assert actions, ('Existing download must remain visible in Downloads. '
                     f'Foreground activity: {resumed_activity()}')
    tap_node(actions[0])
    time.sleep(.5)
    shell('input', 'keyevent', '4')
    shell('input', 'keyevent', '4')
    for screen in ('FavoritesActivity', 'ZeroChillAccountActivity', 'ZeroChillInboxActivity', 'SettingsActivity'):
        shell('am', 'start', '-W', '-n', PKG + '/com.webapp.crazyshit.' + screen)
        if args.recovery_entry and screen == 'ZeroChillAccountActivity':
            recovery_entry(args.output)
        shell('input', 'keyevent', '4')
    # Repeated offline secondary navigation and recreation exposes common teardown regressions.
    for rotation in range(6):
        shell('settings', 'put', 'system', 'accelerometer_rotation', '0')
        shell('settings', 'put', 'system', 'user_rotation', str(rotation % 2))
        shell('am', 'start', '-W', '-n', PKG + '/com.webapp.crazyshit.DownloadedActivity')
        shell('input', 'keyevent', '4')
        time.sleep(.5)
    assert shell('pidof', PKG).strip(), 'App exited during navigation'
    (args.output / 'memory-end.txt').write_text(shell('dumpsys', 'meminfo', PKG))
    log = adb('logcat', '-d', '-v', 'threadtime')
    (args.output / 'logcat.txt').write_text(log)
    assert 'FATAL EXCEPTION' not in log, 'Inspect captured fatal exception'
    assert f'ANR in {PKG}' not in log, 'Inspect captured ZEROCHILL ANR'
    # Verify semantic app settings and unchanged saved stores after startup, too.
    app_prefs = ET.fromstring(shell('cat', DATA + '/shared_prefs/app_prefs.xml'))
    actual_settings = {n.get('name'): (n.tag, n.get('value'), n.text) for n in app_prefs}
    for n in ET.fromstring(fixtures['shared_prefs/app_prefs.xml']):
        assert actual_settings.get(n.get('name')) == (n.tag, n.get('value'), n.text), n.get('name')
    if args.check_launcher:
        assert actual_settings.get('startup_wizard_v1_complete') == ('boolean', 'true', None)
    for relative, expected in fixtures.items():
        if relative in ('shared_prefs/app_prefs.xml', 'shared_prefs/whats_new_state.xml'):
            continue
        assert subprocess.check_output(['adb', 'exec-out', 'cat', DATA + '/' + relative]) == expected
    assert expected_download in shell('sha256sum', download)
    (args.output / 'result.json').write_text(json.dumps({'installed_update':True,
        'first_install_preserved':True, 'uid_preserved':True,
        'seeded_saved_stores_and_download_preserved':True,
        'seeded_smart_cache_preserved':args.smart_cache_fixture,
        'seeded_shittok_preferences_preserved':args.shittok_beta_fixture,
        'interface_styles_applied_and_restarted':args.interface_styles,
        'collection_origins_checked':args.collection_origins,
        'recovery_entry_checked':args.recovery_entry,
        'launcher_upgrade_popup_acknowledged':args.check_launcher,
        'offline_startup_and_navigation':True, 'android':shell('getprop','ro.build.version.release').strip(),
        'limitations':'Synthetic emulator data; no live playback/login or OEM crash reproduction.'}, indent=2))
    temporary.unlink()
    print((args.output / 'result.json').read_text())


if __name__ == '__main__':
    main()
