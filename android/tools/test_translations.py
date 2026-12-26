"""Verify strings, format arguments and plural forms for every language in the APK."""

from pathlib import Path
import re
import unittest
import xml.etree.ElementTree as ET

from verify_apk import SUPPORTED_LOCALES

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
            result.append((0, "%"))
            continue
        if not match[1]:
            position += 1
        result.append((int(match[1] or position), match[2].lower()))
    return sorted(result)


QUANTITIES = {
    **dict.fromkeys(("zh-CN", "zh-TW", "ja", "ko", "vi"), ("other",)),
    **dict.fromkeys(("de", "en", "hi", "tr"), ("one", "other")),
    **dict.fromkeys(("es", "fr", "it", "pt"), ("one", "many", "other")),
    **dict.fromkeys(("ru", "uk"), ("one", "few", "many", "other")),
}


def qualifier(tag):
    return "values" if tag == "en" else "values-" + tag.replace("-", "-r")


class TranslatedResources(unittest.TestCase):
    def test_complete_key_sets_and_format_arguments(self):
        self.assertEqual(set(QUANTITIES), SUPPORTED_LOCALES)
        for module in ("app", "shared"):
            root = ANDROID / module / "src/main/res"
            base = strings(root / "values")
            self.assertTrue(base)
            for tag, quantities in QUANTITIES.items():
                translated = strings(root / qualifier(tag))
                with self.subTest(module=module, locale=tag):
                    self.assertFalse(base.keys() - translated.keys(), base.keys() - translated.keys())
                    self.assertFalse(translated.keys() - base.keys(), translated.keys() - base.keys())
                for key in base.keys() & translated.keys():
                    with self.subTest(module=module, locale=tag, key=key):
                        original = base[key]
                        forms = [translated[key]]
                        if key[0] == "plurals":
                            forms = translated[key].findall("item")
                            self.assertCountEqual((form.get("quantity") for form in forms), quantities)
                            original = original.find("item[@quantity='other']")
                        for form in forms:
                            self.assertTrue("".join(form.itertext()).strip())
                            self.assertEqual(arguments(original), arguments(form))

    def test_reordered_arguments_keep_their_types_and_literal_percent(self):
        def parse(value):
            return arguments(ET.fromstring(f"<string>{value}</string>"))

        self.assertEqual(parse("%1$s · %2$d%%"), parse("%2$d%% (%1$s)"))
        self.assertNotEqual(parse("%1$d%%"), parse("%1$d"))
        self.assertEqual(parse("%s · %d"), parse("%2$d (%1$s)"))
        self.assertNotEqual(parse("%1$d · %2$s"), parse("%1$s · %2$d"))
        self.assertNotEqual(parse("%1$s · %2$d"), parse("%1$s · %1$s"))

    def test_connection_requirements_are_consistent_in_all_languages(self):
        root = ANDROID / "app/src/main/res"
        for tag in SUPPORTED_LOCALES:
            with self.subTest(locale=tag):
                entry = strings(root / qualifier(tag))[("string", "not_compatible_description")]
                for term in ("CP1A", "Google Play", "Android 16", "Android 17", "OnePlus", "OPPO", "realme"):
                    self.assertIn(term, entry.text)
