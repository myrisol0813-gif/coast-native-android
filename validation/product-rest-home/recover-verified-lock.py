#!/usr/bin/env python3
"""One-time recovery of the already verified lock; never authorizes a new digest.
Only the isolated validation workflow invokes this script while the lock is absent.
No repository writes, private data, authentication, build of unverified crates,
or change to the normal build resolver.
"""
import base64
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import tempfile
import threading
import time
import tomllib
import urllib.error
import urllib.request
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

EXPECTED = "0f0afe27f6592b561159e1c2e67e0e876317fd228a9a22e904a1d712aa676ff6"
SOURCE = "registry+https://github.com/rust-lang/crates.io-index"
# Registry snapshots from the actual successful CI resolution windows,
# obtained from the public crates.io-index commit history.
SNAPSHOTS = [
    ("round17_before", "24e4bde2d73af7564d40a6fe964c705645430ce2"),
    ("round17_during", "a60a3c1ba6212723b27455f5db02194ceea054e7"),
    ("round13_during", "45e97733cb8f07827b72b3d1e754871dd6fc9572"),
]
FAILED_WINDOW = ("round18_window", "200245ff49e440806f0cb68e5a5035b4dc87209f")
KNOWN = set(["adler2@2.0.1","arrayref@0.3.9","arrayvec@0.7.9","autocfg@1.5.1","base64@0.23.1","bitflags@2.13.2","bytemuck@1.25.2","bytemuck_derive@1.12.1","byteorder-lite@0.1.0","bytes@1.12.2","cesu8@1.1.0","cfg-if@1.0.5","coast-original-art@0.1.0","color_quant@1.1.0","combine@4.6.9","crc32fast@1.5.6","data-url@0.3.2","euclid@0.22.14","fdeflate@0.3.7","flate2@1.1.11","float-cmp@0.9.0","foldhash@0.2.0","font-types@0.12.7","fontconfig-parser@0.5.9","fontdb@0.24.0","gif@0.14.2","harfrust@0.15.0","image-webp@0.2.5","imagesize@0.15.0","jni-sys-macros@0.4.1","jni-sys@0.3.1","jni-sys@0.4.1","jni@0.21.1","kurbo@0.13.1","libc@0.2.191","log@0.4.35","memchr@2.8.4","memmap2@0.9.12","miniz_oxide@0.8.9","miniz_oxide@0.9.1","num-traits@0.2.19","once_cell@1.21.4","pico-args@0.5.0","png@0.18.1","polycool@0.4.0","proc-macro2@1.0.107","quick-error@2.0.1","quote@1.0.47","read-fonts@0.46.0","resvg@0.50.0","rgb@0.8.53","roxmltree@0.20.0","roxmltree@0.21.2","same-file@1.0.6","simd-adler32@0.3.10","simplecss@0.2.2","siphasher@1.0.4","skrifa@0.49.0","slotmap@1.1.1","smallvec@1.16.6","stable_deref_trait@1.2.1","strict-num@0.1.1","svgtypes@0.16.2","syn@2.0.119","syn@3.0.10","synstructure@0.14.0","thiserror-impl@1.0.69","thiserror@1.0.69","tiny-skia-path@0.12.0","tiny-skia@0.12.0","tinyvec@1.13.3","unicode-bidi@0.3.18","unicode-ident@1.0.27","unicode-script@0.5.9","unicode-vo@0.1.0","usvg@0.50.0","version_check@0.9.5","walkdir@2.5.1","weezl@0.1.12","xmlwriter@0.1.0","yoke-derive@0.8.4","yoke@0.8.4","zerofrom-derive@0.1.8","zerofrom@0.1.8","zlib-rs@0.6.9","zune-core@0.5.4","zune-jpeg@0.5.15"])
ROOT = Path("app/src/main/resthome-rust").resolve()
CARGO = shutil.which("cargo")
assert CARGO, "cargo required"
assert os.environ.get("GITHUB_ACTIONS") == "true", "isolated recovery CI only"
assert os.environ.get("GITHUB_REF") == "refs/heads/validation/excerpt-atomic"
assert not (ROOT / "Cargo.lock").exists(), "existing lock must not be regenerated"

def digest(data):
    return hashlib.sha256(data).hexdigest()

def inspect(data):
    doc = tomllib.loads(data.decode("utf-8"))
    packages = doc["package"]
    versions = {p["name"] + "@" + p["version"] for p in packages}
    assert len(packages) == len(versions)
    for p in packages:
        if p["name"] == "coast-original-art":
            assert p["version"] == "0.1.0" and "source" not in p
        else:
            assert p["source"] == SOURCE
            assert re.fullmatch(r"[0-9a-f]{64}", p["checksum"])
    return packages, versions

def run_at(label, sha):
    # Cargo's source replacement is a byte mirror of the official registry.
    # Keep canonical crates.io source identities in the lock. No index fallback.
    cache = {}
    guard = threading.Lock()
    class Index(BaseHTTPRequestHandler):
        def log_message(self, *_):
            pass
        def do_GET(self):
            path = self.path.lstrip("/")
            if path == "config.json":
                body = b'{"dl":"https://static.crates.io/crates","api":"https://crates.io"}'
            elif re.fullmatch(r"(?:[a-z0-9_-]+/){1,2}[a-z0-9_-]+", path):
                with guard:
                    body = cache.get(path)
                if body is None:
                    url = "https://raw.githubusercontent.com/rust-lang/crates.io-index/" + sha + "/" + path
                    for attempt in range(3):
                        try:
                            with urllib.request.urlopen(url, timeout=20) as response:
                                body = response.read(16 * 1024 * 1024 + 1)
                            if len(body) > 16 * 1024 * 1024:
                                raise ValueError("oversized public index entry")
                            with guard:
                                cache[path] = body
                            break
                        except urllib.error.HTTPError as e:
                            if e.code == 404:
                                self.send_error(404)
                                return
                            if attempt == 2:
                                self.send_error(502)
                                return
                        except (OSError, ValueError):
                            if attempt == 2:
                                self.send_error(502)
                                return
                        time.sleep(attempt + 1)
                if body is None:
                    self.send_error(502)
                    return
            else:
                self.send_error(404)
                return
            self.send_response(200)
            self.send_header("Content-Type", "application/octet-stream")
            self.send_header("Content-Length", str(len(body)))
            self.end_headers()
            self.wfile.write(body)

    with tempfile.TemporaryDirectory(prefix="coast-lock-recovery-") as td:
        work = Path(td) / "crate"
        work.mkdir()
        shutil.copyfile(ROOT / "Cargo.toml", work / "Cargo.toml")
        (work / "src").mkdir()
        # Resolution uses the real manifest, not an executed source file.
        (work / "src/lib.rs").write_text("")
        server = ThreadingHTTPServer(("127.0.0.1", 0), Index)
        thread = threading.Thread(target=server.serve_forever, daemon=True)
        thread.start()
        env = dict(os.environ, CARGO_HOME=str(Path(td) / "cargo"), CARGO_NET_RETRY="1",
                   CARGO_HTTP_TIMEOUT="30")
        try:
            command = [CARGO, "--config", 'source.crates-io.replace-with="historical"',
                       "--config", 'source.historical.registry="sparse+http://127.0.0.1:%d/"' % server.server_port,
                       "generate-lockfile", "--manifest-path", str(work / "Cargo.toml")]
            result = subprocess.run(command, env=env, cwd=work, timeout=240, check=False)
            if result.returncode != 0:
                print("REST_HOME_LOCK_RECOVERY_ERROR snapshot=" + label + " code=" + str(result.returncode), flush=True)
                return None
            raw = (work / "Cargo.lock").read_bytes()
            # Never emit an arbitrary lock or its bytes until the original digest matches.
            packages, versions = inspect(raw)
            print("REST_HOME_LOCK_CANDIDATE snapshot=" + label + " sha256=" + digest(raw)
                  + " packages=" + str(len(packages)) + " logged_matches=" + str(len(KNOWN & versions)), flush=True)
            print("REST_HOME_LOCK_DIFF missing_logged=" + ",".join(sorted(KNOWN - versions))
                  + " additional=" + ",".join(sorted(versions - KNOWN)), flush=True)
            return raw, packages, versions
        except (subprocess.TimeoutExpired, AssertionError, KeyError, ValueError) as e:
            print("REST_HOME_LOCK_RECOVERY_ERROR snapshot=" + label + " category=" + type(e).__name__, flush=True)
            return None
        finally:
            server.shutdown()
            server.server_close()

def audit_metadata(raw, packages):
    # This is only executed for the byte-identical accepted lock. Cargo verifies
    # official package checksums while fetching; metadata executes no build scripts.
    lock = ROOT / "Cargo.lock"
    assert digest(raw) == EXPECTED
    lock.write_bytes(raw)
    try:
        result = subprocess.run([CARGO, "metadata", "--locked", "--format-version", "1",
                                 "--manifest-path", str(ROOT / "Cargo.toml")],
                                check=True, capture_output=True, timeout=240)
        metadata = json.loads(result.stdout)
        expected = {p["name"] + "@" + p["version"] for p in packages if "source" in p}
        seen = set()
        for p in metadata["packages"]:
            if p["source"] is None:
                assert p["name"] == "coast-original-art"
                continue
            assert p["source"] == SOURCE
            key = p["name"] + "@" + p["version"]
            assert key in expected
            seen.add(key)
            # Registry package metadata only. No manifest paths are printed.
            print("REST_HOME_LOCK_LICENSE " + key + " license=" + (p.get("license") or "UNDECLARED")
                  + " license_file=" + str(bool(p.get("license_file"))).lower(), flush=True)
        assert seen == expected, "incomplete dependency metadata"
        assert digest(lock.read_bytes()) == EXPECTED
        print("REST_HOME_LOCK_METADATA_OK registry_packages=" + str(len(seen)), flush=True)
    except BaseException:
        lock.unlink(missing_ok=True)
        raise

def main():
    subprocess.run([CARGO, "--version"], check=True)
    for label, sha in SNAPSHOTS:
        result = run_at(label, sha)
        if result is None:
            continue
        raw, packages, versions = result
        if digest(raw) != EXPECTED:
            continue
        assert len(packages) == 99 and KNOWN <= versions
        print("REST_HOME_LOCK_EXACT_MATCH snapshot=" + label + " sha256=" + EXPECTED, flush=True)
        print("REST_HOME_LOCK_BASE64=" + base64.b64encode(raw).decode("ascii"), flush=True)
        audit_metadata(raw, packages)
        print("REST_HOME_LOCK_RECOVERY_OK", flush=True)
        return
    # The failed window is comparison evidence only, not the actual failed
    # lock (its bytes/digest were not emitted). Never build or adopt it.
    run_at(*FAILED_WINDOW)
    raise SystemExit("Verified lock not recovered; do not run product tests or accept a new digest.")

if __name__ == "__main__":
    main()
