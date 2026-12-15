#!/usr/bin/env python3
"""Disposable debug device only. Real pager/Media3, locally seeded clips, no public sources."""
import argparse
from contextlib import contextmanager
from collections import Counter
import json
import math
from pathlib import Path
import re
import subprocess
import time

PACKAGE = "com.addy37.crazyshitunofficial.dev"
PROBE = PACKAGE + "/com.webapp.crazyshit.SearchShitTokProbeActivity"


def adb(*args):
    return subprocess.check_output(["adb", *map(str, args)], text=True, timeout=20).strip()


def percentiles(samples):
    ordered = sorted(samples)
    return {"n": len(ordered), **{f"p{p}": ordered[math.ceil(len(ordered)*p/100)-1]
                                 for p in (50, 95, 99) if ordered}}


def summarize(log, gestures):
    rows = [dict(re.findall(r"(\w+)=([^\s]+)", line)) for line in log.splitlines()]
    attempts = [row for row in rows if "attempt" in row]
    windows = [row for row in rows if "frames" in row]
    result = {"injected": gestures, "selections": len(attempts),
              "outcomes": dict(Counter(row["outcome"] for row in attempts)),
              "window": windows[-1] if windows else None,
              "downToMotionCommitMs": percentiles([int(r["motionCommitMs"]) for r in rows if "motionCommitMs" in r])}
    for name, ready in (("prepared", "true"), ("unprepared", "false")):
        group = [r for r in attempts if r["ready"] == ready]
        result[name] = {"outcomes": dict(Counter(r["outcome"] for r in group))}
        for key in ("selectionMs", "downMs", "afterSettleMs"):
            result[name][key] = percentiles([int(r[key]) for r in group
                                            if r["outcome"] == "rendered" and int(r[key]) >= 0])
    return result


def memory():
    dump = adb("shell", "dumpsys", "meminfo", PACKAGE)
    return {key: int(kb) for key, kb in re.findall(
        r"(Java Heap|Native Heap|Graphics|TOTAL PSS):\s+(\d+)", dump)}


@contextmanager
def capture(pid, path):
    # Stream only numeric probe events. A busy device can rotate logcat during a long run.
    with path.open("w") as output:
        reader = subprocess.Popen(["adb", "logcat", "--pid=" + pid, "-v", "raw", "-s",
                                   "ZeroChillSwipe:I"], stdout=output)
        try:
            yield
        finally:
            reader.terminate()
            reader.wait(timeout=10)


def run(mode, root, cycles, slow_emulator):
    adb("shell", "am", "force-stop", PACKAGE)
    adb("shell", "am", "start", "-W", "-n", PROBE, "--ez", "overdrive", "true",
        "--es", "preload", mode)
    pid = adb("shell", "pidof", "-s", PACKAGE)

    raw = root / f"{mode}.txt"
    with capture(pid, raw):
        for _ in range(60):
            if "READY mode=" + mode in raw.read_text():
                break
            time.sleep(.5)
        else:
            raise RuntimeError(f"{mode}: no decoded fixture frame or mode mismatch")
        width, height = map(int, adb("shell", "wm", "size").split()[-1].split("x"))
        # Each cycle returns to the start. Exercise slow, fast and direction reversal paths.
        # On software graphics a complete short drag can land between two UI traversals.
        # Lengthen only the deliberate inputs. Keep quick flicks and reversals in the results.
        advance = (1, 2200, 2.5) if slow_emulator else (1, 850, 1.8)
        back = (-1, 1800, 1.5) if slow_emulator else (-1, 480, 1.0)
        gestures = [advance] * 3 + [(1, 100, .16)] * 3 + [(-1, 130, .16), (1, 130, .16)] * 4
        gestures += [back] * 6
        samples = [memory()]
        for cycle in range(cycles):
            for direction, ms, dwell in gestures:
                start, end = height*4//5, height//5
                if direction < 0:
                    start, end = end, start
                adb("shell", "input", "touchscreen", "swipe", width//2, start, width//2, end, ms)
                time.sleep(dwell)
            time.sleep(1)
            samples.append(memory())
            if adb("shell", "pidof", "-s", PACKAGE) != pid:
                raise RuntimeError("fixture process changed")
        adb("shell", "input", "keyevent", "KEYCODE_HOME")
        time.sleep(2)
    log = raw.read_text()
    result = summarize(log, cycles * len(gestures))
    result["attemptSequenceComplete"] = [int(n) for n in re.findall(r"attempt=(\d+)", log)] == list(
        range(1, result["selections"] + 1))
    result["memoryPssKiB"] = samples
    result["mode"] = mode
    result["slowEmulatorInputs"] = slow_emulator
    (root / f"{mode}.json").write_text(json.dumps(result, indent=2) + "\n")
    print(json.dumps(result), flush=True)
    if (not result["window"] or not result["selections"] or not int(result["window"]["frames"])
            or not result["attemptSequenceComplete"] or "READY mode=" + mode not in log):
        print(f"{mode}: incomplete observation, inspect device and logs", flush=True)
        return False
    return True


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("output", type=Path)
    parser.add_argument("--cycles", type=int, default=1, choices=range(1, 26), metavar="1..25")
    parser.add_argument("--slow-emulator", action="store_true", help="longer deliberate input for software rendering")
    args = parser.parse_args()
    args.output.mkdir(parents=True, exist_ok=True)
    observations = [run(policy, args.output, args.cycles, args.slow_emulator) for policy in ("full", "minimal")]
    if not all(observations):
        raise SystemExit("Incomplete observation")
