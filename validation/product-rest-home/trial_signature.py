"""Invoke the structured verifier; no apksigner human-readable digest parsing."""
import re
import subprocess


class SignatureError(ValueError):
    def __init__(self, reason, detail=""):
        self.reason = reason
        self.detail = detail
        super().__init__(reason + (" " + detail if detail else ""))


def verify_apk(signer, apk, expected, classpath):
    if not re.fullmatch(r"[0-9a-f]{64}", expected):
        raise SignatureError("expected_digest")
    # Preserve actual platform CLI cryptographic verification as a separate gate.
    result = subprocess.run([signer, "verify", "--verbose", apk],
                            capture_output=True, text=True, check=False)
    if result.returncode != 0:
        raise SignatureError("cryptographic_verification", "exit=" + str(result.returncode))
    # Same SDK's official apksig library. Only parse our own bounded contract.
    result = subprocess.run(["java", "-cp", classpath, "TrialApkSigner", apk, expected],
                            capture_output=True, text=True, check=False)
    output = result.stdout.strip()
    if result.returncode == 0:
        match = re.fullmatch(r"OK ([0-9a-f]{64})", output)
        if not match:
            raise SignatureError("structured_output")
        actual = match.group(1)
        if actual != expected:
            raise SignatureError("digest_mismatch", "expected=" + expected + " actual=" + actual)
        return actual
    match = re.fullmatch(r"REJECT ([a-z_]+)(?: (.*))?", output)
    if not match:
        raise SignatureError("structured_verifier_exit", "exit=" + str(result.returncode))
    reason, detail = match.group(1), match.group(2) or ""
    allowed = {"argument_contract","expected_digest","cryptographic_verification","signer_count",
               "certificate_missing","certificate_encoding","scheme_signer_count","scheme_identity_mismatch",
               "scheme_evidence_missing","signing_lineage","digest_mismatch","verifier_exception"}
    if reason not in allowed:
        raise SignatureError("structured_output")
    if detail and not re.fullmatch(r"count=[0-9]+|expected=[0-9a-f]{64} actual=[0-9a-f]{64}", detail):
        raise SignatureError("structured_output")
    if reason == "digest_mismatch":
        m = re.fullmatch(r"expected=([0-9a-f]{64}) actual=([0-9a-f]{64})", detail)
        if not m or m.group(1) != expected or m.group(2) == expected:
            raise SignatureError("structured_output")
    raise SignatureError(reason, detail)
