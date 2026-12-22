"""Exercise the two supported Chinese variants, including shared audio UI."""

from pathlib import Path
import re
import unittest
import xml.etree.ElementTree as ET


ANDROID = Path(__file__).resolve().parents[1]
FORMAT = re.compile(r"%%|%(?:(\d+)\$)?[-#+ 0,(]*\d*(?:\.\d+)?([sdfoxegc])", re.I)


def strings(folder):
    return {
        (entry.tag, entry.attrib["name"]): entry
        for resource in folder.glob("*.xml")
        for entry in ET.parse(resource).getroot()
        if entry.tag in ("string", "plurals") and entry.get("translatable") != "false"
    }


def arguments(element):
    position = 0
    result = []
    for match in FORMAT.finditer("".join(element.itertext())):
        if match[0] == "%%":
            continue
        if not match[1]:
            position += 1
        result.append((int(match[1] or position), match[2].lower()))
    return sorted(result)


class ChineseResources(unittest.TestCase):
    def test_translated_strings_and_format_arguments(self):
        for module in ("app", "shared"):
            root = ANDROID / module / "src/main/res"
            base = strings(root / "values")
            self.assertTrue(base)
            for locale in ("zh-rCN", "zh-rTW"):
                translated = strings(root / f"values-{locale}")
                with self.subTest(module=module, locale=locale):
                    self.assertFalse(base.keys() - translated.keys(), base.keys() - translated.keys())
                for key in base.keys() & translated.keys():
                    original, localized = base[key], translated[key]
                    with self.subTest(module=module, locale=locale, key=key):
                        if key[0] == "plurals":
                            original = original.find("item[@quantity='other']")
                            localized = localized.find("item[@quantity='other']")
                        self.assertIsNotNone(localized)
                        self.assertTrue("".join(localized.itertext()).strip())
                        self.assertEqual(arguments(original), arguments(localized))
