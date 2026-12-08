"""Strict single-certificate identity gate for a separately generated test key."""
import re
import subprocess


class SignatureError(ValueError):
    def __init__(self, reason, detail=""):
        self.reason = reason
        self.detail = detail
        super().__init__(reason + (" " + detail if detail else ""))


def fingerprint(value):
    if re.fullmatch(r"[0-9a-fA-F]{64}", value):
        return value.lower()
    if re.fullmatch(r"[0-9a-fA-F]{2}(?::[0-9a-fA-F]{2}){31}", value):
        return value.replace(":", "").lower()
    raise SignatureError("digest_parse")


def verified_identity(output, expected):
    expected = fingerprint(expected)
    lines = [line.strip() for line in output.splitlines()]
    if lines.count("Verifies") != 1:
        raise SignatureError("verification_output_missing")
    counts = [line for line in lines if line.startswith("Number of signers:")]
    if len(counts) != 1 or not re.fullmatch(r"Number of signers: [0-9]+", counts[0]):
        raise SignatureError("signer_count_parse")
    count = int(counts[0].split(":", 1)[1])
    if count != 1:
        raise SignatureError("signer_count", "count=" + str(count))
    # Only numbered signer 1 is accepted. SDK-targeted/rotated and additional
    # certificate identities are not part of this deliberately unrotated trial.
    records = [line for line in lines if "certificate SHA-256 digest:" in line]
    numbered = {int(m.group(1)) for line in lines if (m := re.match(r"^Signer #([0-9]+)\b", line))}
    if numbered - {1} or len(records) > 1:
        raise SignatureError("signer_count", "digestRecords=" + str(len(records)))
    if len(records) != 1 or not records[0].startswith("Signer #1 certificate SHA-256 digest: "):
        raise SignatureError("digest_parse", "digestRecords=" + str(len(records)))
    actual = fingerprint(records[0].split(": ", 1)[1])
    if actual != expected:
        raise SignatureError("digest_mismatch", "expected=" + expected + " actual=" + actual)
    return actual


def verify_apk(signer, apk, expected):
    result = subprocess.run([signer, "verify", "--verbose", "--print-certs", apk],
                            capture_output=True, text=True, check=False)
    if result.returncode != 0:
        raise SignatureError("cryptographic_verification", "exit=" + str(result.returncode))
    return verified_identity(result.stdout, expected)
