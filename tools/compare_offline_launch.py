#!/usr/bin/env python3
"""Small offline launch comparison on the existing disposable upgrade emulator."""
import argparse
import json
from pathlib import Path
import re
from statistics import median
import tempfile
import time

from verify_release_upgrade import DATA, PKG, adb, prefs, root_transport, shell

SPLASH = PKG + '/com.webapp.crazyshit.SplashActivity'
HOME = PKG + '/com.webapp.crazyshit.NativeMainActivity'


def reset_install(apk):
    if f'package:{PKG}' in shell('pm', 'list', 'packages', PKG).splitlines():
        adb('uninstall', PKG)
    adb('install', apk)
    uid = shell('stat', '-c', '%u', DATA).strip()
    label = shell('ls', '-dZ', DATA).split()[0]
    with tempfile.TemporaryDirectory() as scratch:
        fixture = Path(scratch) / 'app_prefs.xml'
        fixture.write_bytes(prefs(startup_wizard_v1_complete=True, access_notice_2_8_3_accepted=True,
                                  xmegadrive_access_setup_v1_repair_handled=True))
        directory = DATA + '/shared_prefs'
        shell('mkdir', '-p', directory)
        adb('push', fixture, directory + '/' + fixture.name)
        shell('chown', '-R', uid + ':' + uid, directory)
        shell('chmod', '600', directory + '/' + fixture.name)
        shell('chcon', '-R', label, directory)


def launch(component, *flags):
    start = time.monotonic()
    output = shell('am', 'start', '-W', *flags, '-n', component)
    assert 'Status: ok' in output, output
    total = re.search(r'^TotalTime: (\d+)$', output, re.M)
    return {'am_total_ms': int(total[1]) if total else None,
            'host_adb_elapsed_ms': round((time.monotonic() - start) * 1000)}


def samples(apk):
    reset_install(apk)
    results = []
    for _ in range(3):
        shell('am', 'force-stop', PKG)
        adb('logcat', '-c')
        shell('dumpsys', 'gfxinfo', PKG, 'reset')
        sample = {'cold_splash': launch(SPLASH)}
        deadline = time.monotonic() + 12
        while time.monotonic() < deadline:
            logs = adb('logcat', '-d', '-s', 'ActivityTaskManager:I')
            if 'Displayed ' + HOME in logs or 'Displayed ' + PKG + '/.NativeMainActivity' in logs:
                break
            time.sleep(.2)
        else:
            raise RuntimeError('Native shell first draw was not reported after the splash')
        # Retain the actual ActivityTaskManager durations for Splash and NativeMain separately.
        sample['displayed'] = [line.split('Displayed ', 1)[1] for line in logs.splitlines()
                               if 'Displayed ' + PKG in line]
        pid = shell('pidof', PKG).strip()
        shell('am', 'start', '-a', 'android.settings.SETTINGS')
        sample['foreground_resume'] = launch(HOME, '--activity-single-top')
        sample['resume_retained_process'] = bool(pid and pid == shell('pidof', PKG).strip())
        stats = shell('dumpsys', 'gfxinfo', PKG)
        sample['gfxinfo'] = [line.strip() for line in stats.splitlines()
                             if re.search(r'Janky frames:|Total frames rendered:|95th percentile:|99th percentile:', line)]
        results.append(sample)
    return results


def summarize(group):
    summary = {}
    for phase in ('cold_splash', 'foreground_resume'):
        for metric in ('am_total_ms', 'host_adb_elapsed_ms'):
            values = [s[phase][metric] for s in group if s[phase][metric] is not None]
            if values:
                summary[phase + '_' + metric] = median(values)
    for label, metric in (('95th percentile', 'gfx_p95_ms'), ('99th percentile', 'gfx_p99_ms'),
                          ('Janky frames', 'gfx_janky_frames')):
        values = []
        for sample in group:
            match = re.search(r'^' + label + r':\s*(\d+)', '\n'.join(sample['gfxinfo']), re.M)
            if match:
                values.append(int(match[1]))
        if values:
            summary[metric] = median(values)
    return summary


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--baseline', required=True)
    parser.add_argument('--candidate', required=True)
    parser.add_argument('--output', type=Path, required=True)
    args = parser.parse_args()
    root_transport()
    scale = shell('settings', 'get', 'global', 'animator_duration_scale').strip()
    try:
        shell('settings', 'put', 'global', 'animator_duration_scale', '1')
        report = {name: samples(apk) for name, apk in
                  [('baseline', args.baseline), ('candidate', args.candidate)]}
        for group in report.values():
            assert all(s['resume_retained_process'] for s in group), 'Foreground process restarted'
        report['medians'] = {group: summarize(report[group]) for group in ('baseline', 'candidate')}
        report['conditions'] = ('Android 35 offline emulator, identical first-launch fixture, three force-stopped '
                                'splash and retained-process foreground samples per APK. ADB wall time includes '
                                'host overhead. gfxinfo covers each combined sample; live media remains unmeasured.')
        args.output.write_text(json.dumps(report, indent=2) + '\n')
        print('Offline startup comparison: ' + json.dumps(report['medians']))
    finally:
        if scale == 'null':
            shell('settings', 'delete', 'global', 'animator_duration_scale')
        else:
            shell('settings', 'put', 'global', 'animator_duration_scale', scale)


if __name__ == '__main__':
    main()
