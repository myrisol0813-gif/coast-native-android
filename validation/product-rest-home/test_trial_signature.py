import unittest
from unittest.mock import patch
from types import SimpleNamespace
from trial_signature import SignatureError, verified_identity, verify_apk

GOOD = "12ab" * 16
BAD = "34cd" * 16


def output(digest=GOOD, count=1):
    return f"Verifies\nNumber of signers: {count}\nSigner #1 certificate SHA-256 digest: {digest}\n"


class TrialSignatureTest(unittest.TestCase):
    def rejects(self, value, reason):
        with self.assertRaises(SignatureError) as result:
            verified_identity(value, GOOD)
        self.assertEqual(result.exception.reason, reason)

    def test_exact(self):
        self.assertEqual(verified_identity(output(), GOOD), GOOD)

    def test_case_and_colons(self):
        formatted = ":".join(GOOD[i:i+2].upper() for i in range(0, 64, 2))
        self.assertEqual(verified_identity(output(formatted), GOOD), GOOD)

    def test_wrong_cert(self):
        self.rejects(output(BAD), "digest_mismatch")

    def test_multiple(self):
        self.rejects(output(count=2), "signer_count")
        self.rejects(output() + f"Signer #2 certificate SHA-256 digest: {BAD}\n", "signer_count")
        self.rejects(output() + f"Signer #3 certificate DN: CN=Other\n", "signer_count")
        self.rejects(output() + f"Signer #1 certificate SHA-256 digest: {GOOD}\n", "signer_count")

    def test_missing(self):
        self.rejects("Verifies\nNumber of signers: 1\n", "digest_parse")
        self.rejects("Verifies\n", "signer_count_parse")
        self.rejects(output(count=0), "signer_count")

    def test_malformed(self):
        self.rejects(output(GOOD[:-1]), "digest_parse")
        self.rejects(output(GOOD + "xx"), "digest_parse")
        self.rejects(output().replace("Signer #1", "Signer (minSdkVersion=26)"), "digest_parse")
        self.rejects(output().replace("Verifies", "DOES NOT VERIFY"), "verification_output_missing")

    @patch("trial_signature.subprocess.run")
    def test_actual_verify_exit_cannot_be_ignored(self, run):
        run.return_value = SimpleNamespace(returncode=1, stdout=output())
        with self.assertRaises(SignatureError) as result:
            verify_apk("apksigner", "test.apk", GOOD)
        self.assertEqual(result.exception.reason, "cryptographic_verification")
        self.assertEqual(run.call_args.args[0], ["apksigner", "verify", "--verbose", "--print-certs", "test.apk"])


if __name__ == "__main__":
    unittest.main()
