import struct
import unittest

from verify_apk import (
    RELEASE_CERTIFICATE, check_app_resources, check_listening_shortcut, check_metadata, check_native_library, check_permissions, check_signer,
)

PACKAGE = ("package: name='me.kavishdevar.librepods' versionCode='200000004' versionName='2.0.0-alpha.4'\n"
           "minSdkVersion:'33'\ntargetSdkVersion:'37'")
OTHER_KEY = "ad" * 32


def arm64_library(align=16384, offset=0):
    header = struct.pack("<16sHHIQQQIHHHHHH", b"\x7fELF\x02\x01", 3, 183, 1, 0, 64, 0, 0, 64, 56, 1, 0, 0, 0)
    return header + struct.pack("<IIQQQQQQ", 1, 5, offset, 0, 0, 120, 120, align)


class PackageChecks(unittest.TestCase):
    def test_version_code_matches_the_build_stage_and_build_number(self):
        for name, code in [("2.0.0-alpha.5", 200000005), ("2.1.9-beta.17", 201090117),
                           ("2.1.9-rc.99", 201090299), ("2.1.9", 201090301), ("2.1.9", 201090399)]:
            candidate = PACKAGE.replace("2.0.0-alpha.4", name).replace("200000004", str(code))
            self.assertEqual(name, check_metadata(candidate, "release"))
        for wrong in [PACKAGE.replace("alpha.4", "alpha.5"), PACKAGE.replace("alpha", "rc"),
                      PACKAGE.replace("200000004", "200000000"), PACKAGE.replace("200000004", "invalid"),
                      PACKAGE.replace("200000004", "0200000004"), PACKAGE.replace("alpha.4", "alpha.04"),
                      PACKAGE.replace("alpha.4", "alpha.100"), PACKAGE.replace("2.0.0-", "2.0.100-"),
                      PACKAGE.replace("versionCode=", "missing="), PACKAGE.replace("versionName=", "missing="),
                      PACKAGE.replace("2.0.0-", "20.0.0-"), PACKAGE.replace("2.0.0-", "02.0.0-"),
                      PACKAGE.replace("2.0.0-alpha.4", "2.0.0"), "", "missing"]:
            with self.subTest(package=wrong), self.assertRaises(ValueError):
                check_metadata(wrong, "release")

    def test_foss_keeps_android_13_and_the_expected_target(self):
        for wrong in [PACKAGE.replace("'33'", "'34'"), PACKAGE.replace("'37'", "'33'"),
                      PACKAGE.splitlines()[0]]:
            with self.assertRaisesRegex(ValueError, "SDK"):
                check_metadata(wrong, "release")

    def test_native_alignment_is_checked_inside_the_zip_entry(self):
        check_native_library("arm64-v8a", "valid.so", arm64_library())
        for lib in [b"", arm64_library(4096), arm64_library(24576), arm64_library(offset=1),
                    arm64_library()[:-1], arm64_library().replace(b"ELF", b"BAD")]:
            with self.assertRaises(ValueError):
                check_native_library("arm64-v8a", "invalid.so", lib)

    def test_library_must_match_the_directory(self):
        for abi in ["x86", "x86_64", "armeabi-v7a"]:
            with self.assertRaises(ValueError):
                check_native_library(abi, "wrong.so", arm64_library())

    def test_compiled_shortcut_keeps_the_package_literal_and_private(self):
        name = "me.kavishdevar.librepods"
        manifest = f"""
        E: activity (line=1)
          A: android:name(0x01)="{name}.shortcuts.ListeningShortcutActivity"
          A: android:exported(0x02)=false
        E: meta-data (line=2)
          A: android:name(0x01)="android.app.shortcuts"
          A: android:resource(0x04)=@0x7f130001
        """
        resources = "resource 0x7f130001 xml/shortcuts\n    () (file) res/b7.xml type=XML"

        def check(target, kind="release", raw=manifest, table=resources):
            def xml(path):
                self.assertEqual("res/b7.xml", path)
                return f"""
                E: shortcut (line=5)
                  A: android:shortcutId(0x01)="toggle_listening_mode"
                  A: android:enabled(0x02)=true
                  E: intent (line=6)
                    A: android:targetPackage(0x03)={target}
                    A: android:targetClass(0x04)="{name}.shortcuts.ListeningShortcutActivity"
                    A: android:action(0x05)="{name}.action.TOGGLE_LISTENING_MODE"
                """
            check_listening_shortcut(raw, table, xml, kind)

        check(f'"{name}"')
        check(f'"{name}.preview"', "preview")
        for wrong in ['@0x7f100104', f'"{name}.preview"', '""']:
            with self.assertRaisesRegex(ValueError, "shortcut intent"):
                check(wrong)
        with self.assertRaisesRegex(ValueError, "shortcut intent"):
            check(f'"{name}"', "preview")
        with self.assertRaisesRegex(ValueError, "private"):
            check(f'"{name}"', raw=manifest.replace("false", "true"))
        with self.assertRaisesRegex(ValueError, "compiled"):
            check(f'"{name}"', table=resources.replace("0x7f130001", "0x7f130002"))

    def test_resolve_launcher_layers_and_every_locale_config_after_r8(self):
        app = """  E: uses-feature (line=1)
    A: android:name(0x0204)="android.software.companion_device_setup"
    A: android:required(0x0205)=false
  E: application (line=2)
    A: android:icon(0x0201)=@0x1
    A: android:roundIcon(0x0202)=@0x1
    A: android:localeConfig(0x0203)=@0x3
"""
        icon = "E: adaptive-icon (line=1)\n" + "".join(
            f"  E: {layer} (line=1)\n    A: android:drawable(0x23)=@0x2\n"
            for layer in ("background", "foreground", "monochrome")
        )
        resources = """resource 0x1 mipmap/icon
  (anydpi) (file) res/a.xml type=XML
resource 0x2 drawable/layer
  () (file) res/b.xml type=XML
resource 0x3 xml/locale_config
  () (file) res/c.xml type=XML
  (v35) (file) res/d.xml type=XML
"""
        locales = "".join(
            f'  E: locale (line=2)\n    A: android:name(0x1)="{tag}"\n'
            for tag in "en de es fr hi it ja ko pt ru tr uk vi zh-CN zh-TW".split()
        )
        pages = {"res/a.xml": icon, "res/c.xml": locales, "res/d.xml": locales}
        check_app_resources(app, resources, pages.__getitem__)
        with self.assertRaisesRegex(ValueError, "must be optional"):
            check_app_resources(app.replace("=false", "=true"), resources, pages.__getitem__)
        for broken in (
            {**pages, "res/a.xml": icon.replace("monochrome", "invalid")},
            {**pages, "res/a.xml": icon.replace("@0x2", "@0x3")},
            {**pages, "res/c.xml": locales.replace("zh-CN", "zh-TW")},
            {**pages, "res/d.xml": locales.replace("vi", "en")},
            {**pages, "res/d.xml": locales * 2},
        ):
            with self.assertRaises(ValueError):
                check_app_resources(app, resources, broken.__getitem__)

    def test_sdk_certificate_formats(self):
        for signer in ["Signer #1", "V2 Signer:", "V3.1 Signer:"]:
            check_signer(f"{signer} certificate SHA-256 digest: {RELEASE_CERTIFICATE}", "release")
            check_signer(f"{signer} certificate SHA-256 digest: {OTHER_KEY}", "debug")

    def test_reject_wrong_key_missing_and_multiple_signers(self):
        signed = f"Signer #1 certificate SHA-256 digest: {RELEASE_CERTIFICATE}"
        other = f"Signer #2 certificate SHA-256 digest: {OTHER_KEY}"
        for output, kind in [(signed, "debug"), (other, "release"), ("", "release"),
                             (signed + "\n" + other, "release")]:
            with self.assertRaises(ValueError):
                check_signer(output, kind)

    def test_preview_is_distinct_from_standard_and_release(self):
        preview = (PACKAGE.replace("librepods", "librepods.preview")
                   .replace("alpha.4", "alpha.4-foss-preview") + "\napplication-label:'LibrePods FOSS Test'")
        self.assertEqual("2.0.0-alpha.4-foss-preview", check_metadata(preview, "preview"))
        for wrong in [PACKAGE, preview.replace(".preview", ""), preview.replace("-foss-preview", ""),
                      preview.replace(" FOSS Test", ""), preview + "\napplication-debuggable"]:
            with self.assertRaises(ValueError):
                check_metadata(wrong, "preview")
        for kind in ("debug", "unsigned", "release"):
            with self.assertRaises(ValueError):
                check_metadata(preview, kind)
        with self.assertRaises(ValueError):
            check_signer(f"Signer #1 certificate SHA-256 digest: {RELEASE_CERTIFICATE}", "preview")
        check_signer(f"Signer #1 certificate SHA-256 digest: {OTHER_KEY}", "preview")

    def test_packaged_foss_permissions(self):
        connect = "uses-permission: name='android.permission.BLUETOOTH_CONNECT'"
        scan = "uses-permission: name='android.permission.BLUETOOTH_SCAN' usesPermissionFlags='neverForLocation'"
        ok = f"{connect}\n{scan}"
        check_permissions(ok)
        for missing in ("", connect, scan):
            with self.assertRaisesRegex(ValueError, "Missing Bluetooth"):
                check_permissions(missing)
        for extra in ("android.permission.INTERNET", "android.permission.ACCESS_NETWORK_STATE",
                      "android.permission.REQUEST_COMPANION_RUN_IN_BACKGROUND",
                      "android.permission.ACCESS_COARSE_LOCATION", "android.permission.ACCESS_FINE_LOCATION",
                      "android.permission.ACCESS_BACKGROUND_LOCATION", "android.permission.FOREGROUND_SERVICE_LOCATION",
                      "com.android.vending.BILLING"):
            for tag in ("uses-permission", "uses-permission-sdk-23", "uses-permission-sdk-33"):
                with self.assertRaisesRegex(ValueError, "Unexpected FOSS"):
                    check_permissions(f"{ok}\n{tag}: name='{extra}'")

    def test_nearby_scans_still_disclaim_location_in_the_final_apk(self):
        connect = "uses-permission: name='android.permission.BLUETOOTH_CONNECT'"
        scan = "uses-permission: name='android.permission.BLUETOOTH_SCAN'"
        flag = " usesPermissionFlags='neverForLocation'"
        check_permissions(f"{connect}\n{scan}{flag}")
        for row in (scan, scan + " usesPermissionFlags='unknown'", scan + "\n" + scan + flag):
            with self.assertRaisesRegex(ValueError, "neverForLocation"):
                check_permissions(f"{connect}{flag}\n{row}")

    def test_only_accept_foss_release(self):
        self.assertEqual("2.0.0-alpha.4", check_metadata(PACKAGE, "release"))
        debug = PACKAGE.replace("alpha.4", "alpha.4-debug") + "\napplication-debuggable"
        self.assertEqual("2.0.0-alpha.4-debug", check_metadata(debug, "debug"))
        for package in [debug, PACKAGE + "\napplication-debuggable", PACKAGE.replace("alpha.4", "alpha.4-play"),
                        PACKAGE.replace("librepods", "librepods.test")]:
            with self.assertRaises(ValueError):
                check_metadata(package, "release")
