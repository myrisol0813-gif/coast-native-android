import unittest
from unittest.mock import patch
from types import SimpleNamespace
from trial_signature import SignatureError, verify_apk

GOOD = "12ab" * 16
BAD = "34cd" * 16

def result(code, stdout=""):
    return SimpleNamespace(returncode=code, stdout=stdout)

class TrialSignatureTest(unittest.TestCase):
    @patch("trial_signature.subprocess.run")
    def test_exact_structured(self, run):
        run.side_effect=[result(0),result(0,"OK "+GOOD+"\n")]
        self.assertEqual(verify_apk("apksigner","test.apk",GOOD,"sdk.jar:classes"),GOOD)
        self.assertEqual(run.call_args_list[0].args[0],["apksigner","verify","--verbose","test.apk"])
        self.assertEqual(run.call_args_list[1].args[0],["java","-cp","sdk.jar:classes","TrialApkSigner","test.apk",GOOD])
    @patch("trial_signature.subprocess.run")
    def test_cli_failure(self, run):
        run.return_value=result(1,"OK "+GOOD)
        with self.assertRaises(SignatureError) as e: verify_apk("s","a",GOOD,"cp")
        self.assertEqual(e.exception.reason,"cryptographic_verification")
        self.assertEqual(run.call_count,1)
    @patch("trial_signature.subprocess.run")
    def test_wrong(self, run):
        run.side_effect=[result(0),result(1,"REJECT digest_mismatch expected="+GOOD+" actual="+BAD)]
        with self.assertRaises(SignatureError) as e: verify_apk("s","a",GOOD,"cp")
        self.assertEqual(e.exception.reason,"digest_mismatch")
    @patch("trial_signature.subprocess.run")
    def test_missing_or_multi(self, run):
        for count in (0,2):
            run.side_effect=[result(0),result(1,"REJECT signer_count count="+str(count))]
            with self.assertRaises(SignatureError) as e: verify_apk("s","a",GOOD,"cp")
            self.assertEqual(e.exception.reason,"signer_count")
    @patch("trial_signature.subprocess.run")
    def test_malformed(self, run):
        for raw in ("", "OK "+GOOD[:-1], "OK "+GOOD+"\nOK "+GOOD):
            run.side_effect=[result(0),result(0,raw)]
            with self.assertRaises(SignatureError) as e: verify_apk("s","a",GOOD,"cp")
            self.assertEqual(e.exception.reason,"structured_output")
    @patch("trial_signature.subprocess.run")
    def test_failed_structured_cannot_pass(self, run):
        run.side_effect=[result(0),result(1,"OK "+GOOD)]
        with self.assertRaises(SignatureError) as e: verify_apk("s","a",GOOD,"cp")
        self.assertEqual(e.exception.reason,"structured_verifier_exit")
    @patch("trial_signature.subprocess.run")
    def test_defense_in_depth(self, run):
        run.side_effect=[result(0),result(0,"OK "+BAD)]
        with self.assertRaises(SignatureError) as e: verify_apk("s","a",GOOD,"cp")
        self.assertEqual(e.exception.reason,"digest_mismatch")

if __name__=="__main__": unittest.main()
