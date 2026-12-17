"""Follow the signed-out Shows UI with Maestro MCP on a disposable networked AVD."""
import json
import os
from pathlib import Path
import subprocess
import sys
import time

out = Path(os.environ["EVIDENCE"])
app = 'com.addy37.crazyshitunofficial.dev'
device = os.environ["ANDROID_SERIAL"]
mcp = Path(__file__).with_name("maestro_mcp.py")


def invoke(name, tool, **arguments):
    command = [sys.executable, str(mcp), tool, json.dumps(dict(arguments, device_id=device))]
    if tool == 'take_screenshot':
        command += ['--image', str(out / (name + '.jpg'))]
    with (out / (name + '.json')).open('w') as log:
        return subprocess.run(command, stdout=log, timeout=100).returncode == 0


def visit(name, commands, seconds=1):
    ok = invoke(name + '-flow', 'run', yaml=f'appId: {app}\n---\n{commands}\n')
    time.sleep(seconds)
    # Collect evidence on failure, too. Navigation success alone cannot establish
    # that a provider loaded its media or a thumbnail was decoded.
    captured = invoke(name, 'take_screenshot')
    invoke(name + '-tree', 'inspect_screen')
    print(name, 'reached' if ok else 'unconfirmed', flush=True)
    return ok and captured


dismiss = """- runFlow:
    when:
      visible: "NOT NOW"
    commands:
      - tapOn: "NOT NOW"
- runFlow:
    when:
      visible: "Wait"
    commands:
      - tapOn: "Wait"
"""
if not visit('search', dismiss + """- tapOn: "Search Shows"
- assertVisible: "Close search"
- inputText: "funny"
- hideKeyboard""", 9):
    raise RuntimeError('Inspect search capture')
if not visit('menu', dismiss + '''- tapOn: "Close search"
- runFlow:
    when:
      visible: "NOT NOW"
    commands:
      - tapOn: "NOT NOW"
- tapOn: "More Shows options"'''):
    raise RuntimeError('Inspect menu capture')
if not visit('category', dismiss + """- runFlow:
    when:
      notVisible: "Search Shows"
    commands:
      - pressKey: Back
- runFlow:
    when:
      notVisible: "Search Shows"
    commands:
      - tapOn: "Shows tab|Shows"
- assertVisible: "Search Shows"
- scrollUntilVisible:
    element:
      text: "CrazyShit Categories"
    direction: DOWN
    centerElement: true
    timeout: 65000
- tapOn: "Open Funny"
- assertVisible: "Share Funny"
""", 6):
    raise RuntimeError('Inspect category capture')
if visit('share', '- tapOn: "Share Funny"\n- assertVisible: "Close share menu"'):
    visit('return-from-share', '- pressKey: Back')
if visit('range', '- tapOn: "Choose episode range.*"\n- assertVisible: "Jump to episodes"'):
    visit('selection', '- tapOn: "Episodes 11–20"\n- assertVisible: "Choose episode range, current 11–20"')
if not visit('watch', '- tapOn: "(?i)(play first episode|resume episode)"', 8):
    raise RuntimeError('Inspect episode availability')
if not visit('back', '- pressKey: Back\n- assertVisible: "Share Funny"'):
    raise RuntimeError('Playback return not confirmed')
if not visit('shelf-return', '- pressKey: Back\n- assertVisible: "CrazyShit Categories"'):
    raise RuntimeError('Shelf position not confirmed')
