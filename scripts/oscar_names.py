#!/usr/bin/env python3
"""Writes app/src/oscar/res/values-*/oscar_names.xml: HeliBoard's translated texts that contain its name, with Oscar's.

Run it after taking a new HeliBoard version (scripts/merge-upstream.sh does). With --check it changes nothing and fails
if the files are out of date.
"""
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
MAIN = ROOT / "app/src/main/res"
OSCAR = ROOT / "app/src/oscar/res"
# text -> Oscar's name in it, and all of the text for translations that spell HeliBoard in another way
NAMES = {
    "spell_checker_service_name": ("Oscar AI Keyboard", "Oscar AI Keyboard Spell Checker"),
    "ime_settings": ("Oscar AI", "Oscar AI Settings"),
    "android_spell_checker_settings": ("Oscar AI Keyboard", "Oscar AI Keyboard Spell Checker Settings"),
}


def texts():
    """path -> content of each file that Oscar needs"""
    result = {}
    for folder in sorted(MAIN.glob("values-*")):
        lines = []
        for source in sorted(folder.glob("*.xml")):
            content = source.read_text(encoding="utf-8")
            for name, (oscar, fallback) in NAMES.items():
                for text in re.findall(rf'<string name="{name}"[^>]*>(.*?)</string>', content, re.S):
                    text = text.replace("HeliBoard", oscar) if "HeliBoard" in text else fallback
                    lines.append(f'    <string name="{name}">{text}</string>\n')
        if lines:
            result[OSCAR / folder.name / "oscar_names.xml"] = (
                '<?xml version="1.0" encoding="utf-8"?>\n<!-- written by scripts/oscar_names.py -->\n<resources>\n'
                + "".join(lines) + "</resources>\n")
    return result


def main():
    wanted = texts()
    old = {path: path.read_text(encoding="utf-8") for path in OSCAR.glob("values-*/oscar_names.xml")}
    if "--check" in sys.argv:
        if wanted != old:
            sys.exit("Oscar's names are out of date: run scripts/oscar_names.py")
        return
    for path in old.keys() - wanted.keys():
        path.unlink()
    for path, content in wanted.items():
        path.parent.mkdir(exist_ok=True)
        path.write_text(content, encoding="utf-8", newline="\n")
    print(f"{len(wanted)} languages written")


main()
