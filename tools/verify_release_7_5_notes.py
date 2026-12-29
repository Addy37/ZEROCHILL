#!/usr/bin/env python3
"""Verify the coordinated GitHub, update dialog, and bundled release copy."""
import pathlib
import sys
import xml.etree.ElementTree as ET

title = "# ZEROCHILL 7.5: The Experience Update"
version, code = sys.argv[1:]
release = pathlib.Path("RELEASE_NOTES.md").read_text()
bundled = pathlib.Path("app/src/main/res/raw/whats_new_7_0.md").read_text()
assert pathlib.Path("RELEASE_VERSION").read_text().strip() == version
assert pathlib.Path("RELEASE_VERSION_CODE").read_text().strip() == code
assert f"`{code}`" in release
summary = release.split("\n\n")[1]
assert len(summary) <= 180 and "\n" not in summary
if version == "7.5.0":
    assert code == "7005085"
    assert summary == "Five independent ShitTok feeds, new sources, smarter search, custom collections, redesigned menus and smoother playback. NO LIMITS. ALL CONTENT."
    assert summary.endswith("NO LIMITS. ALL CONTENT.")
    highlights = [line[2:] for line in bundled.splitlines() if line.startswith("- ")]
    assert len(highlights) == 8
    assert all(len(line) <= 90 for line in highlights)
elif version == "7.6.0":
    assert code == "7006000"
    title = "# ZEROCHILL 7.6: The Smart Update"
    strings = {node.attrib["name"]: node.text for node in ET.parse(
        "app/src/main/res/values/release_7_5_1.xml").getroot()}
    assert summary == strings["whats_new_summary"] == "Smarter gallery caching, simpler Settings, better Spotlight filters and animated navigation."
    bullets = [line for line in release.splitlines() if line.startswith("- ")]
    assert len(bullets) == 6 and all(len(line) <= 90 for line in bullets)
    assert bundled.splitlines() == [title, "", summary, "", *bullets]
    assert ("## " + strings["pawchive_preview_notice_title"] + "\n\n"
            + strings["pawchive_preview_notice_body"].replace("\\'", "'") + "\n") in release
elif version == "7.7.0":
    assert code == "7007000"
    title = "# ZEROCHILL 7.7: The Social Update"
    strings = {node.attrib["name"]: node.text for node in ET.parse(
        "app/src/main/res/values/release_7_5_1.xml").getroot()}
    assert summary == strings["whats_new_summary"] == "Your profile. Your friends. Your rules. Share videos, control your privacy, and enjoy smoother galleries with a more reliable Smart Cache."
    bullets = [line for line in release.splitlines() if line.startswith("- ")]
    assert len(bullets) == 8 and all(len(line) <= 90 for line in bullets)
    assert bundled.splitlines() == [title, "", summary, "", *bullets]
    assert ("## " + strings["pawchive_preview_notice_title"] + "\n\n"
            + strings["pawchive_preview_notice_body"].replace("\\'", "'") + "\n") in release
elif version in ("7.7.1", "7.7.2"):
    expected_code, bullet_count = {"7.7.1": ("7007100", 5), "7.7.2": ("7007902", 2)}[version]
    assert code == expected_code
    title = f"# ZEROCHILL {version}"
    strings = {node.attrib["name"]: node.text for node in ET.parse(
        "app/src/main/res/values/release_7_5_1.xml").getroot()}
    assert summary == strings["whats_new_summary"]
    bullets = [line for line in release.splitlines() if line.startswith("- ")]
    assert len(bullets) == bullet_count and all(len(line) <= 90 for line in bullets)
    assert bundled.splitlines() == [title, "", summary, "", *bullets]
elif version in ("9.1.0", "9.2.0", "9.3.0"):
    assert code == {"9.1.0": "9001009", "9.2.0": "9002006", "9.3.0": "9003001"}[version]
    title = "# ZEROCHILL " + version.removesuffix(".0")
    strings = {node.attrib["name"]: node.text for node in ET.parse(
        "app/src/main/res/values/release_7_5_1.xml").getroot()}
    assert summary == strings["whats_new_summary"]
    bullets = [line for line in release.splitlines() if line.startswith("- ")]
    assert len(bullets) == 5 and all(len(line) <= 90 for line in bullets)
    assert bundled.splitlines() == [title, "", summary, "", *bullets]
elif version == "9.0.0":
    assert code == "9000000"
    title = "# ZEROCHILL 9.0 — The Overdrive Update"
    strings = {node.attrib["name"]: node.text for node in ET.parse(
        "app/src/main/res/values/release_7_5_1.xml").getroot()}
    assert summary == strings["whats_new_summary"] and "Live Dock" in summary
    bullets = [line for line in release.splitlines() if line.startswith("- ")]
    assert len(bullets) == 8 and all(len(line) <= 90 for line in bullets)
    assert bundled.splitlines() == [title, "", summary, "", *bullets]
elif version == "8.0.0":
    assert code == "8000000"
    title = "# ZEROCHILL 8.0: The Gadzooks Update"
    strings = {node.attrib["name"]: node.text for node in ET.parse(
        "app/src/main/res/values/release_7_5_1.xml").getroot()}
    assert summary == strings["whats_new_summary"] == "Make ShitTok yours with Your Mix and Following, smoother gallery transitions, and more reliable OnlyFap galleries."
    bullets = [line for line in release.splitlines() if line.startswith("- ")]
    assert len(bullets) == 5 and all(len(line) <= 90 for line in bullets)
    assert bundled.splitlines() == [title, "", summary, "", *bullets]
else:
    assert version == "7.5.1" and code == "7005100"
    title = "# ZEROCHILL 7.5.1"
    strings = {node.attrib["name"]: node.text for node in ET.parse(
        "app/src/main/res/values/release_7_5_1.xml").getroot()}
    assert summary == strings["whats_new_summary"] == "Better previews. Smarter search."
    bullets = [line for line in release.splitlines() if line.startswith("- ")]
    assert len(bullets) == 3
    assert bundled.splitlines() == [title, "", summary, "", *bullets]
    assert ("## " + strings["pawchive_preview_notice_title"] + "\n\n"
            + strings["pawchive_preview_notice_body"].replace("\\'", "'") + "\n") in release
assert release.splitlines()[0] == bundled.splitlines()[0] == title
print(title.removeprefix("# "))
print(summary)
