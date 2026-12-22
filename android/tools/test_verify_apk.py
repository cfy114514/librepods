import unittest

from verify_apk import RELEASE_CERTIFICATE, check_metadata, check_signer

PACKAGE = "package: name='me.kavishdevar.librepods' versionCode='200000004' versionName='2.0.0-alpha.4'"
OTHER_KEY = "ad" * 32


class PackageChecks(unittest.TestCase):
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

    def test_only_accept_foss_release(self):
        self.assertEqual("2.0.0-alpha.4", check_metadata(PACKAGE, "release"))
        debug = PACKAGE.replace("alpha.4", "alpha.4-debug") + "\napplication-debuggable"
        self.assertEqual("2.0.0-alpha.4-debug", check_metadata(debug, "debug"))
        for package in [debug, PACKAGE + "\napplication-debuggable", PACKAGE.replace("alpha.4", "alpha.4-play"),
                        PACKAGE.replace("librepods", "librepods.test")]:
            with self.assertRaises(ValueError):
                check_metadata(package, "release")
