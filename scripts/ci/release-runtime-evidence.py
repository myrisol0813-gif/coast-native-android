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

def output(*args):
    return subprocess.check_output(args, text=True, stderr=subprocess.DEVNULL).strip()

def original(path, label):
    require(path.is_file(), "TOOLCHAIN_NOTICE_MISSING")
    size = path.stat().st_size
    # Public installed license-document identity and length only. Preserve
    # even zero-length auxiliary placeholders; they do not satisfy a notice.
    print(f"RELEASE_TOOLCHAIN_SOURCE kind={label} file={path.name} bytes={size}", flush=True)
    require(size <= BUNDLE_LIMIT, "TOOLCHAIN_NOTICE_SIZE")
    b = path.read_bytes()
    require(len(b) == size and b"\0" not in b, "TOOLCHAIN_NOTICE_FORMAT")
    return b

def remote(url):
    with urllib.request.urlopen(urllib.request.Request(url, headers={"User-Agent":"Coast-release-notices/1.0"}), timeout=45) as r:
        b = r.read(LIMIT + 1)
    require(0 < len(b) <= LIMIT and b"\0" not in b, "RUST_UPSTREAM_NOTICE")
    return b

def prepare():
    require(not DEST.exists(), "TOOLCHAIN_NOTICE_ALREADY_EXISTS")
    rust = output("rustc", "-vV")
    commit = re.search(r"(?m)^commit-hash: ([0-9a-f]{40})$", rust)
    require(commit is not None, "RUST_COMMIT")
    sysroot = pathlib.Path(output("rustc", "--print", "sysroot"))
    ndk = pathlib.Path(os.environ["ANDROID_HOME"]) / "ndk/27.2.12479018"
    require(re.search(r"(?m)^Pkg.Revision\s*=\s*27\.2\.12479018\s*$", (ndk/"source.properties").read_text()), "NDK_REVISION")
    docs = sysroot/"share/doc/rust"
    files = []
    for label, folder in (("Rust installed standard library", docs), ("Android NDK 27.2.12479018", ndk)):
        candidates = [p for p in sorted(folder.iterdir()) if p.is_file() and NOTICE.fullmatch(p.name)]
        require(sum(p.stat().st_size for p in candidates) + sum(len(data) for _, data in files) <= BUNDLE_LIMIT, "TOOLCHAIN_BUNDLE_LIMIT")
        found = [(p.name, original(p, "ndk" if folder == ndk else "rust")) for p in candidates]
        require(any(data for _, data in found), "TOOLCHAIN_NOTICE_MISSING")
        if folder == ndk:
            require(any(n.upper()=="NOTICE" and data for n,data in found) and any("TOOLCHAIN" in n.upper() and data for n,data in found), "NDK_RUNTIME_NOTICES")
        files.extend((label+"/"+n, b) for n,b in found)
    base = "https://raw.githubusercontent.com/rust-lang/rust/" + commit.group(1) + "/"
    for name in ("LICENSE-MIT","LICENSE-APACHE"):
        b = remote(base+name)
        require((b"Permission is hereby granted" in b if name.endswith("MIT") else b"Apache License" in b), "RUST_UPSTREAM_LICENSE")
        files.append(("Rust exact upstream "+commit.group(1)+"/"+name,b))
    result = bytearray(("Actual release toolchain notices\n"+rust+"\nNDK: 27.2.12479018\nRust corresponding source: https://github.com/rust-lang/rust/tree/"+commit.group(1)+"\nNDK source: https://android.googlesource.com/platform/ndk/+/refs/tags/ndk-r27c\n").encode())
    for name,b in files:
        result.extend(("\n===== "+name+" SHA256 "+sha(b)+" =====\n").encode())
        result.extend(b)
        result.extend(b"\n")
    require(len(result)<=BUNDLE_LIMIT, "TOOLCHAIN_BUNDLE_LIMIT")
    DEST.write_bytes(result)
    print(f"RELEASE_TOOLCHAIN_NOTICES_OK originals={len(files)} bytes={len(result)} sha256={sha(result)}")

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
    # Actual Cargo build uses the same checked lock. Check the fetched crate
    # archives and manifests against the already inspected R31 inventory.
    work=pathlib.Path("app/build/rest-home-rust-work")
    lock=work/"Cargo.lock"
    require(sha(lock.read_bytes())=="0f0afe27f6592b561159e1c2e67e0e876317fd228a9a22e904a1d712aa676ff6","CARGO_LOCK_DRIFT")
    metadata=json.loads(subprocess.check_output(["cargo","metadata","--locked","--offline","--format-version","1","--manifest-path",str(work/"Cargo.toml")],stderr=subprocess.DEVNULL))
    pkgs={(p["name"],p["version"]):p for p in metadata["packages"] if (p.get("source") or "").startswith("registry+")}
    require(set(pkgs)=={(x["name"],x["version"]) for x in INV["rust"]},"RUST_INVENTORY_DRIFT")
    for x in INV["rust"]:
        p=pathlib.Path(pkgs[x["name"],x["version"]]["manifest_path"])
        src=p.parent
        crate=src.parent.parent.parent/"cache"/src.parent.name/(x["name"]+"-"+x["version"]+".crate")
        require(sha(p.read_bytes())==x["manifestSha256"] and sha(crate.read_bytes())==x["crateSha256"],"RUST_ARTIFACT_DRIFT")
    print(f"RELEASE_EXACT_RUNTIME_INPUTS_OK android={len(actual)} rust={len(pkgs)}")

def verify_apk(path):
    require(DEST.is_file() and 0 < DEST.stat().st_size <= BUNDLE_LIMIT,"TOOLCHAIN_BUNDLE_LIMIT")
    b=DEST.read_bytes()
    require(b.startswith(("Actual release toolchain notices\n"+output("rustc","-vV")+"\n").encode()),"TOOLCHAIN_VERSION_DRIFT")
    with zipfile.ZipFile(path) as z:
        require(z.read("assets/licenses/"+DEST.name)==b,"TOOLCHAIN_APK_BYTES")
    print(f"RELEASE_TOOLCHAIN_APK_OK sha256={sha(b)}")

if __name__=="__main__":
    try:
        if sys.argv[1]=="prepare": prepare()
        elif sys.argv[1]=="inputs": verify_inputs()
        elif sys.argv[1]=="apk": verify_apk(sys.argv[2])
        else: raise ValueError("ARGUMENT_CONTRACT")
    except Exception as e:
        code=str(e)
        print("RELEASE_RUNTIME_EVIDENCE_FAILED reason="+(code if re.fullmatch(r"[A-Z_]+",code) else type(e).__name__))
        sys.exit(1)
