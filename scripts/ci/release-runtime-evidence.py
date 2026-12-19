"""Release evidence from the actual toolchain and actual resolved product inputs."""
import hashlib
import json
import os
import pathlib
import re
import subprocess
import sys
import urllib.request
import zipfile

ROOT = pathlib.Path("app/src/main/assets/licenses")
DEST = ROOT / "toolchain-runtime-notices.txt"
INV = json.loads(pathlib.Path("scripts/ci/runtime-license-inventory.json").read_text())
sha = lambda b: hashlib.sha256(b).hexdigest()
NOTICE = re.compile(r"(?i)(?:(?:licen[cs]es?|copying|copyright|notice|unlicense|third[-_ ]?party[-_ ]?(?:notices?|licen[cs]es?))(?:[._ -].*)?|AL2\.0|LGPL2\.1|DEPENDENCIES)")
LIMIT = 8 * 1024 * 1024
# The aggregate bound is below the APK updater cap; no original is truncated.
BUNDLE_LIMIT = 128 * 1024 * 1024

def require(ok, reason):
    if not ok:
        raise ValueError(reason)

def verify_inputs():
    rows=(pathlib.Path(os.environ["RUNNER_TEMP"])/"runtime-artifacts.tsv").read_text().splitlines()
    actual={}
    for row in rows:
        g,a,v,n,t,e,c,p=row.split("\t")
        key=(g+":"+a+":"+v,n,t,e,c or "none")
        digest=sha(pathlib.Path(p).read_bytes())
        require(key not in actual or actual[key]==digest,"RUNTIME_ARTIFACT_CONFLICT")
        actual[key]=digest
    expected={(x["gav"],a["name"],a["type"],a["extension"],a["classifier"]):a["sha256"] for x in INV["android"] for a in x["artifacts"]}
    if actual != expected:
        # Public component identity and SHA-256 only, never cache paths.
        def describe(key, digest):
            require(all(re.fullmatch(r"[A-Za-z0-9_.+:-]+", part) for part in key), "UNEXPECTED_PUBLIC_COMPONENT_ID")
            return " ".join(key) + " sha256=" + digest
        for key in sorted(actual.keys() - expected.keys()):
            print("RELEASE_RUNTIME_ADDED " + describe(key, actual[key]), flush=True)
        for key in sorted(expected.keys() - actual.keys()):
            print("RELEASE_RUNTIME_MISSING " + describe(key, expected[key]), flush=True)
        for key in sorted(actual.keys() & expected.keys()):
            if actual[key] != expected[key]:
                print("RELEASE_RUNTIME_CHANGED " + describe(key, actual[key]) + " expectedSha256=" + expected[key], flush=True)
        print(f"RELEASE_RUNTIME_DIFF actual={len(actual)} expected={len(expected)}", flush=True)
    require(actual==expected,"RUNTIME_ARTIFACT_INVENTORY_DRIFT")
    print(f"RELEASE_EXACT_RUNTIME_INPUTS_OK android={len(actual)} rust=0")

def verify_apk(path):
    with zipfile.ZipFile(path) as z:
        require(not any(n.endswith("/libcoast_original_art.so") or n=="assets/licenses/"+DEST.name for n in z.namelist()), "RETIRED_NATIVE_COMPONENT_PRESENT")

if __name__=="__main__":
    try:
        if sys.argv[1]=="inputs": verify_inputs()
        elif sys.argv[1]=="apk": verify_apk(sys.argv[2])
        else: raise ValueError("ARGUMENT_CONTRACT")
    except Exception as e:
        code=str(e)
        print("RELEASE_RUNTIME_EVIDENCE_FAILED reason="+(code if re.fullmatch(r"[A-Z_]+",code) else type(e).__name__))
        sys.exit(1)
