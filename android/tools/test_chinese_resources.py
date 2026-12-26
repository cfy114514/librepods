"""Check complete translations and localized controls shared across all supported locales."""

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


class TranslatedResources(unittest.TestCase):
    def test_first_run_and_permission_actions_in_every_locale(self):
        root = ANDROID / "app/src/main/res"
        keys = {
            "app_language", "app_language_system", "app_language_unavailable",
            "welcome_to_appname", "onboarding_read_privacy", "privacy_policy", "i_agree", "not_supported",
            "permissions", "required_permissions", "optional_permissions", "bluetooth",
            "permission_description_bluetooth", "notifications", "permission_description_notification",
            "permission_description_phone", "permission_healthconnect", "permission_description_healthconnect",
            "permission_overlay", "permission_description_overlay", "permissions_grant_all", "permissions_continue",
            "permission_granted", "permission_not_granted", "permission_open_settings",
            "permission_bluetooth_recovery", "permission_overlay_unavailable", "clear_text", "scene_close",
        }
        for locale in sorted(root.glob("values*")):
            if not (locale / "strings.xml").exists():
                continue
            translated = strings(locale)
            for key in keys:
                with self.subTest(locale=locale.name, name=key):
                    self.assertIn(("string", key), translated)
                    self.assertTrue("".join(translated[("string", key)].itertext()).strip())

    def test_translated_strings_and_format_arguments(self):
        for module in ("app", "shared"):
            root = ANDROID / module / "src/main/res"
            base = strings(root / "values")
            self.assertTrue(base)
            plurals = {
                "zh-rCN": {"other"}, "zh-rTW": {"other"},
                "it": {"one", "many", "other"}, "ru": {"one", "few", "many", "other"},
                "hi": {"one", "other"},
            }
            for locale, quantities in plurals.items():
                translated = strings(root / f"values-{locale}")
                with self.subTest(module=module, locale=locale):
                    self.assertFalse(base.keys() - translated.keys(), base.keys() - translated.keys())
                for key in base.keys() & translated.keys():
                    original, localized = base[key], translated[key]
                    with self.subTest(module=module, locale=locale, key=key):
                        forms = [localized]
                        if key[0] == "plurals":
                            forms = localized.findall("item")
                            self.assertCountEqual((form.get("quantity") for form in forms), quantities)
                            original = original.find("item[@quantity='other']")
                        for form in forms:
                            self.assertTrue("".join(form.itertext()).strip())
                            self.assertEqual(arguments(original), arguments(form))


class LocalizedControls(unittest.TestCase):
    def test_stem_widget_and_overlay_controls(self):
        root = ANDROID / "app/src/main/res"
        files = ("overlay_style.xml", "widget_style.xml", "stem_modes.xml", "stem_media.xml", "listening_shortcut.xml",
                 "stem_shortcuts.xml", "device_connection.xml")
        controls = {
            ("string", item.attrib["name"]): item
            for file in files
            for item in ET.parse(root / "values" / file).getroot()
            if item.tag == "string" and item.get("translatable") != "false"
        }
        self.assertTrue(controls)
        for directory in sorted(root.glob("values-*")):
            # Theme and API qualifiers do not define a translation.
            if not (directory / "strings.xml").is_file():
                continue
            translated = strings(directory)
            for key, default in controls.items():
                with self.subTest(locale=directory.name, name=key[1]):
                    self.assertIn(key, translated)
                    local = translated[key]
                    self.assertTrue("".join(local.itertext()).strip())
                    self.assertEqual(arguments(default), arguments(local))
