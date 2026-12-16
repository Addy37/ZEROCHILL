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
def shelf(name):
    return dismiss + f'''- runFlow:
    when:
      notVisible: "Search Shows"
    commands:
      - tapOn: "Shows tab|Shows"
- assertVisible: "Search Shows"
- scrollUntilVisible:
    element:
      text: "{name}"
    direction: DOWN
    centerElement: true
    timeout: 45000
'''
cs=visit('crazyshit',shelf('CrazyShit Categories')+"""- assertNotVisible: "(?i)Open CS Productions"
- assertVisible: "(?i)Open Accidents" """,4)
bh=visit('baddiehub',shelf('BaddieHub Categories'),4)
if bh:
    tree=json.load(open(out/'baddiehub-tree.json'))['content'][0]['text']
    import re
    names=re.findall(r'"a11y":\s*"Open ([^"]+)"',tree)
    candidates=[n for n in names if n.lower() in ('anal','arab','asian','bbw','big ass','big boobs','blonde','ebony','latina','outdoor','brunette','solo','pov','tattoos','toys')]
    if not candidates:
        raise RuntimeError('Inspect visible titles')
    ok=visit('category',dismiss + f'''- tapOn: "Open {candidates[0]}"
- extendedWaitUntil:
    visible: "(?i)Play first episode"
    timeout: 22000''',6)
    if ok:
        ok=invoke("launch","run",yaml=f'appId: {app}\n---\n- tapOn: "(?i)Play first episode"\n')
        time.sleep(12)
        invoke('watch-tree','inspect_screen')
        ok=ok and visit('return','- pressKey: Back\n- assertVisible: "(?i)(play first episode|resume episode)"')
        if ok: ok=visit('restored','- pressKey: Back\n- assertVisible: "BaddieHub Categories"')
    assert ok
assert cs and bh
