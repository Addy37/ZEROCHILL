"""Walk the live Shows rails by their Android accessibility bounds on an empty CI emulator."""
from pathlib import Path
import io
from PIL import Image
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET

out = Path(sys.argv[1])
pkg = 'com.addy37.crazyshitunofficial.dev'
headings = ('CrazyShit Shows', 'EFukt Series', 'CrazyShit Categories', 'Kaotic Categories',
            'BaddieHub Categories', 'XMegaDrive')


def shell(*args):
    return subprocess.check_output(['adb', 'shell', *map(str, args)], timeout=25, text=True)


def tree():
    for attempt in range(3):
        data = shell('uiautomator', 'dump', '/sdcard/shows.xml')
        if 'dumped' in data:
            nodes = list(ET.fromstring(shell('cat', '/sdcard/shows.xml')).iter('node'))
            wait = next((n for n in nodes if n.get('resource-id') == 'android:id/aerr_wait'), None)
            if wait is None:
                return nodes
            snap(f'anr-{int(time.time())}')
            tap(wait)
            time.sleep(4)
        time.sleep(1)
    raise RuntimeError('Accessibility tree unavailable')


def label(node):
    return node.get('content-desc') or node.get('text', '')


def bounds(node):
    return list(map(int, re.findall(r'\d+', node.get('bounds'))))


def snap(name):
    raw = subprocess.check_output(['adb', 'exec-out', 'screencap', '-p'], timeout=30)
    screen = Image.open(io.BytesIO(raw)).convert('RGB')
    screen.thumbnail((576, 1280))
    screen.save(out / (name + '.jpg'), quality=79)


def tap(node):
    l, t, r, b = bounds(node)
    shell('input', 'tap', (l + r) // 2, (t + b) // 2)


def rail(nodes, name):
    heading = next((n for n in nodes if label(n) == name), None)
    if heading is None:
        return []
    top = bounds(heading)[3]
    stop = min([bounds(n)[1] for n in nodes if label(n) in headings and bounds(n)[1] > top] + [height - 100])
    return [n for n in nodes if label(n).startswith('Open ') and n.get('package') == pkg
            and top <= bounds(n)[1] and bounds(n)[3] <= stop and bounds(n)[2] - bounds(n)[0] >= 120]


width, height = map(int, re.findall(r'(\d+)x(\d+)', shell('wm', 'size'))[-1])
nodes = tree()
if not any(label(n) == 'Search Shows' for n in nodes):
    cancel = next((n for n in nodes if label(n) == 'NOT NOW'), None)
    if cancel is not None:
        tap(cancel)
        time.sleep(10)
        nodes = tree()
    tab = next((n for n in nodes if label(n) in ('Shows', 'Shows tab')), None)
    if tab is not None:
        tap(tab)
        time.sleep(12)
        nodes = tree()
snap('top')
if not any(label(n) in ('Search Shows', 'This Week', *headings) for n in nodes):
    (out / 'missed.xml').write_text(''.join(ET.tostring(n, encoding='unicode') for n in nodes[:1]))
    raise RuntimeError('Could not reach Shows')
seen = set()
# Advance by less than the viewport. Repeated headings are harmless after a Back.
for page in range(12):
    nodes = tree()
    snap(f'home-{page:02d}')
    for index, name in enumerate(headings):
        heading = next((n for n in nodes if label(n) == name), None)
        if heading is None:
            continue
        # Bring both rows above the floating dock before moving horizontally.
        # Short, deliberate drags avoid flinging past a heading on a fast AVD.
        for _ in range(2):
            top = bounds(heading)[1]
            if top < height * .31:
                break
            delta = min(int(height * .45), top - int(height * .17))
            start = int(height * .76)
            shell('input', 'swipe', width//2, start, width//2, start-delta, 950)
            time.sleep(.6)
            nodes = tree()
            heading = next((n for n in nodes if label(n) == name), None)
            if heading is None or abs(bounds(heading)[1] - top) < 10:
                break
        for step in range(32):
            cards = rail(nodes, name)
            if not cards:
                break
            y = (bounds(cards[0])[1] + bounds(cards[0])[3]) // 2
            if bounds(cards[0])[3] > height - 220 or bounds(cards[0])[3] - bounds(cards[0])[1] < 160:
                break
            snap(f'shelf-{index}-{page}-{step:02d}')
            for card in cards:
                key = (name, label(card))
                if key in seen or bounds(card)[3] > height - 175:
                    continue
                tap(card)
                time.sleep(2)
                if 'NativeFeedBrowserActivity' not in shell('dumpsys', 'activity', 'activities').split('mResumedActivity')[-1][:800] and 'NativeFeedBrowserActivity' not in shell('dumpsys', 'window', 'windows').split('mCurrentFocus=')[-1][:250]:
                    snap(f'unconfirmed-{index}-{page}-{step}')
                    if 'NativeFeedBrowserActivity' not in shell('dumpsys', 'activity', 'top'):
                        continue
                seen.add(key)
                detail = tree()
                snap(f'detail-{len(seen):03d}')
                with (out / 'index.tsv').open('a') as log:
                    print(len(seen), *key, sep='\t', file=log)
                if not any('EPISODE' in label(n).upper() and any(c.isdigit() for c in label(n)) for n in detail):
                    time.sleep(4)
                    snap(f'settled-{len(seen):03d}')
                shell('input', 'keyevent', 'BACK')
                time.sleep(.85)
            print('Rail', index, 'step', step, 'visited', len(seen), flush=True)
            shell('input', 'swipe', int(.84*width), y, int(.17*width), y, 600)
            time.sleep(.6)
            nodes = tree()
            if [label(n) for n in cards] == [label(n) for n in rail(nodes, name)]:
                break
    shell('input', 'swipe', width//2, int(height*.75), width//2, int(height*.32), 650)
    time.sleep(.9)
    if any(label(n) == headings[-1] for n in nodes) and rail(nodes, headings[-1]):
        break
    previous = [(label(n), bounds(n)) for n in nodes if label(n) in headings]
    if previous and previous == [(label(n), bounds(n)) for n in tree() if label(n) in headings]:
        break
if not seen:
    raise RuntimeError('No live collection cards reached')
