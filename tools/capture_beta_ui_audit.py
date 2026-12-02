#!/usr/bin/env python3
"""Capture an offline UI smoke pass on the disposable signed upgrade emulator."""
import argparse
import pathlib
import re
import subprocess
import time
import xml.etree.ElementTree as ET

from verify_release_upgrade import PKG, adb, shell, tap_node, ui_dump


def launch(activity, *extras):
    result = shell('am', 'start', '-W', '-n', f'{PKG}/com.webapp.crazyshit.{activity}', *extras)
    if 'Status: ok' not in result:
        raise AssertionError(result)


def find_label(xml, label):
    return [node for node in ET.fromstring(xml).iter('node')
            if label in (node.get('text'), node.get('content-desc'))]


def capture(output, name, label, selected=False, landscape=False):
    for attempt in range(3):
        xml = ui_dump()
        (output / f'{name}.xml').write_text(xml)
        (output / f'{name}.png').write_bytes(
            subprocess.check_output(['adb', 'exec-out', 'screencap', '-p'], timeout=30))
        matching = find_label(xml, label)
        rotated = ET.fromstring(xml).get('rotation') in ('1', '3')
        if (not landscape or rotated) and any(
                not selected or node.get('selected') == 'true' for node in matching):
            print(f'{name}: {label}', flush=True)
            return xml
        if attempt < 2:
            time.sleep(1)
    raise AssertionError(f'{name}: could not find {label!r} in the accessibility tree')


def tap_label(xml, label, bottom=False):
    nodes = find_label(xml, label)
    if not nodes:
        raise AssertionError(f'No visible control labeled {label!r}')
    if bottom:
        nodes.sort(key=lambda node: int(re.findall(r'\d+', node.get('bounds'))[1]), reverse=True)
    tap_node(nodes[0])


def back():
    shell('input', 'keyevent', 'KEYCODE_BACK')


def scroll_library_to_collections(xml):
    width, height = map(int, re.findall(r'\d+x\d+', shell('wm', 'size'))[-1].split('x'))
    for _ in range(5):
        if find_label(xml, 'My Collections'):
            return
        x = str(width // 2)
        shell('input', 'swipe', x, str(height * 3 // 4), x, str(height // 3), '380')
        xml = ui_dump()


def audit_primary(output):
    launch('NativeMainActivity')
    main = ui_dump()
    for tab, marker in (('ShitTok', 'ShitTok content feeds'), ('Shows', 'Search Shows'),
                        ('OnlyFap', 'Search OnlyFap creators'), ('Library', 'Library media hub')):
        tap_label(main, tab, bottom=True)
        main = capture(output, tab.lower(), marker)
    tap_label(main, 'Global Search')
    search = capture(output, 'spotlight', 'Close search')
    tap_label(search, 'OnlyFap search')
    capture(output, 'spotlight-onlyfap', 'OnlyFap search', selected=True)
    back()
    # The first Back can be handled by the IME. The overlay should close on the next Back.
    current = ui_dump()
    if find_label(current, 'Close search'):
        back()
    main = capture(output, 'library-return', 'More')
    scroll_library_to_collections(main)
    main = capture(output, 'library-collections', 'My Collections')
    tap_label(main, 'More')
    capture(output, 'more', 'Close More')


def audit_smart_cache_landscape(output):
    size = re.search(r'Override size: (\d+x\d+)', shell('wm', 'size'))
    density = re.search(r'Override density: (\d+)', shell('wm', 'density'))
    try:
        # Phone browsing is intentionally portrait. Switch to a tablet-width configuration.
        shell('am', 'force-stop', PKG)
        shell('wm', 'size', '960x1440')
        shell('wm', 'density', '240')
        shell('wm', 'user-rotation', 'lock', '1')
        launch('SmartCacheActivity')
        capture(output, 'smart-cache-landscape', 'Smart Cache', landscape=True)
    finally:
        shell('wm', 'user-rotation', 'lock', '0')
        shell('wm', 'size', size[1] if size else 'reset')
        shell('wm', 'density', density[1] if density else 'reset')


def audit(output):
    shell('settings', 'put', 'system', 'accelerometer_rotation', '0')
    shell('settings', 'put', 'system', 'user_rotation', '0')
    shell('am', 'force-stop', PKG)
    adb('logcat', '-c')
    failures = []
    try:
        audit_primary(output)
    except (AssertionError, subprocess.SubprocessError) as error:
        failures.append(f'Primary navigation: {error}')
    for name, activity, label, extras in (
        ('creator-favorites', 'CreatorsActivity', 'Favorite creators', ()),
        ('creator-gallery', 'OnlyFapGalleryActivity', 'AuditCreator', (
            '--es', 'browser_title', 'AuditCreator', '--es', 'browser_bunkr_creator_query',
            'AuditCreator')),
        ('account-signed-out', 'ZeroChillAccountActivity', 'Account', ()),
        ('notifications', 'UpdateInboxActivity', 'Notifications', ()),
        ('settings', 'SettingsActivity', 'Settings', ()),
        ('onboarding', 'StartupWizardActivity', 'Your entertainment. Your rules.', (
            '--ez', 'startup_wizard_preview', 'true')),
        ('smart-cache', 'SmartCacheActivity', 'Smart Cache', ()),
    ):
        try:
            launch(activity, *extras)
            capture(output, name, label)
            if name == 'smart-cache':
                audit_smart_cache_landscape(output)
        except (AssertionError, subprocess.SubprocessError) as error:
            failures.append(f'{name}: {error}')
    log = adb('logcat', '-d', '-v', 'threadtime')
    if 'FATAL EXCEPTION' in log or f'ANR in {PKG}' in log:
        failures.append('Inspect emulator log for a crash or ANR')
    if failures:
        (output / 'failures.txt').write_text('\n'.join(failures) + '\n')
        raise AssertionError('\n'.join(failures))


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--output', type=pathlib.Path, required=True)
    args = parser.parse_args()
    args.output.mkdir(parents=True, exist_ok=True)
    try:
        audit(args.output)
    finally:
        (args.output / 'logcat.txt').write_text(adb('logcat', '-d', '-v', 'threadtime'))
        shell('settings', 'put', 'system', 'user_rotation', '0')


if __name__ == '__main__':
    main()
