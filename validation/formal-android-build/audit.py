"""Audit the actual default debug APK without printing content or credentials."""
import hashlib
import json
import pathlib
import re
import struct
import sys
import zipfile


def require(ok, code):
    if not ok:
        raise ValueError(code)


def main():
    apk = pathlib.Path(sys.argv[1])
    require(apk.stat().st_size <= 256 * 1024 * 1024, "UPDATER_SIZE_LIMIT")
    print(f"FORMAL_APK_SIZE_OK bytes={apk.stat().st_size}")
    root = pathlib.Path("app/src/main/assets/rest-home/masters")
    lock_bytes = (root / "source-lock.json").read_bytes()
    lock = json.loads(lock_bytes)["files"]
    require(len(lock) == 89, "MASTER_COUNT")
    prefix = "assets/rest-home/masters/"
    interaction_root = pathlib.Path("app/src/main/assets/rest-home/interaction")
    interaction_bytes = (interaction_root / "manifest.json").read_bytes()
    interaction = json.loads(interaction_bytes)
    interaction_assets = interaction["assets"]
    interaction_hashes = interaction["gitBlobSha"]
    require(len(interaction_assets) == 13 and set(interaction_assets) == set(interaction_hashes)
            and len(set(interaction_assets.values())) == 13, "INTERACTION_COUNT")
    interaction_prefix = "assets/rest-home/interaction/"
    strong = re.compile(rb"(?:\bsk-(?:proj-)?[A-Za-z0-9_-]{20,}\b|\bgh[pousr]_[A-Za-z0-9_]{25,}\b|\bgithub_pat_[A-Za-z0-9_]{25,}\b|\bAIza[A-Za-z0-9_-]{30,}\b|\bAKIA[A-Z0-9]{16}\b|-----BEGIN (?:[A-Z ]+ )?PRIVATE KEY-----)")
    literal = re.compile(rb"(?:api[_-]?key|password|passwd|secret|access[_-]?token|authorization|bearer|passphrase)[\"']?\s*[:=]\s*[\"'][^\"'\r\n]{3,}[\"']", re.I)
    suspect_name = re.compile(r"(?:^|/)(?:\.env(?:\.[^/]+)?|[^/]+\.(?:jks|keystore|p12|pem|sqlite|db)|[^/]*(?:backup|credential|secret)[^/]*\.(?:json|zip|txt))$", re.I)
    with zipfile.ZipFile(apk) as z:
        infos = z.infolist()
        names = {x.filename for x in infos}
        require(len(names) == len(infos), "DUPLICATE_APK_PATH")
        require(all(not p.startswith("/") and ".." not in p.split("/") for p in names), "UNSAFE_APK_PATH")
        require(z.read(prefix + "source-lock.json") == lock_bytes, "MASTER_LOCK_BYTES")
        require({p for p in names if p.startswith(prefix) and not p.endswith("/")} == {prefix + p for p in lock} | {prefix + "source-lock.json"}, "MASTER_PATH_SET")
        for p, digest in lock.items():
            b = (root / p).read_bytes()
            blob = hashlib.sha1(f"blob {len(b)}\0".encode() + b).hexdigest()
            require(blob == digest and z.read(prefix + p) == b, "MASTER_BYTES")
        print("FORMAL_MASTERS_OK files=89 sourceAndApkExact=true")
        require(z.read(interaction_prefix + "manifest.json") == interaction_bytes,
                "INTERACTION_MANIFEST_BYTES")
        interaction_paths = {interaction_prefix + p for p in interaction_assets.values()} | {
            interaction_prefix + "manifest.json"
        }
        require({p for p in names if p.startswith(interaction_prefix) and not p.endswith("/")}
                == interaction_paths, "INTERACTION_PATH_SET")
        for key, p in interaction_assets.items():
            require(re.fullmatch(r"[a-zA-Z0-9_-]+\.svg", p) is not None, "INTERACTION_PATH")
            b = (interaction_root / p).read_bytes()
            blob = hashlib.sha1(f"blob {len(b)}\0".encode() + b).hexdigest()
            require(blob == interaction_hashes[key] and z.read(interaction_prefix + p) == b,
                    "INTERACTION_BYTES")
        # Rest-home ships only the owner-approved locked original SVG/JSON
        # sets. User-imported PNGs and instrumentation fixtures are runtime/test only.
        require({p for p in names if p.startswith("assets/rest-home/") and not p.endswith("/")}
                == ({prefix + p for p in lock} | {prefix + "source-lock.json"} | interaction_paths),
                "REST_HOME_RELEASE_ASSET_SET")
        require(not any("rest-home-private-png" in p.lower() or
                        "r95-synthetic" in p.lower() or "r95-invalid" in p.lower() or
                        p.lower().endswith(("/badges.json", ".zip.gz.b64", ".zip.b64"))
                        for p in names), "RUNTIME_PRIVATE_OR_TEST_ASSET")
        print("FORMAL_INTERACTIONS_OK files=13 sourceAndApkExact=true")
        print("FORMAL_PRIVATE_BADGE_APK_SCOPE_OK runtimeOnly=true")
        for abi, machine in (("arm64-v8a", 183), ("x86_64", 62)):
            b = z.read(f"lib/{abi}/libcoast_original_art.so")
            require(b[:6] == b"\x7fELF\x02\x01" and struct.unpack_from("<H", b, 18)[0] == machine, "RENDERER_ELF")
        renderer = {p.split("/")[1] for p in names if p.endswith("/libcoast_original_art.so")}
        require(renderer == {"arm64-v8a", "x86_64"}, "RENDERER_ABIS")
        native = [i for i in infos if i.filename.startswith("lib/") and "onnxruntime" in i.filename]
        require({i.filename.split("/")[1] for i in native} >= {"arm64-v8a", "armeabi-v7a", "x86_64", "x86"}, "ONNX_ABIS")
        require(all(i.compress_type == zipfile.ZIP_DEFLATED for i in native), "ONNX_COMPRESSION")
        for p, sha in {
            "assets/coast-embedding/model.onnx": "15b717c382bcb518ba457b93ea6850ede7f4f1cd8937454aa06972366cd19bcc",
            "assets/coast-embedding/vocab.txt": "45bbac6b341c319adc98a532532882e91a9cefc0329aa57bac9ae761c27b291c",
        }.items():
            require(hashlib.sha256(z.read(p)).hexdigest() == sha, "EMBEDDING_DIGEST")
        require("assets/coast-embedding/NOTICE.txt" in names, "EMBEDDING_NOTICE")
        print("FORMAL_NATIVE_MODEL_OK rendererABIs=2 onnxABIs=4 modelAndVocabExact=true")
        # Read every entry to EOF (CRC checked by zipfile); bounded windows retain regex overlap.
        # This is a limited pattern scan, not an exhaustive secret or license certification.
        scanned = total = strong_hits = literal_hits = name_hits = 0
        for i in infos:
            if i.is_dir():
                continue
            name_hits += bool(suspect_name.search(i.filename))
            found_strong = found_literal = False
            tail = b""
            with z.open(i) as f:
                while block := f.read(1024 * 1024):
                    total += len(block)
                    data = tail + block
                    found_strong |= bool(strong.search(data))
                    found_literal |= bool(literal.search(data))
                    tail = data[-4096:]
            scanned += 1
            strong_hits += found_strong
            literal_hits += found_literal
        notices = sum(bool(re.search(r"(?:license|notice)", p, re.I)) for p in names)
        print(f"FORMAL_APK_SCREEN entries={scanned} uncompressedBytes={total} strongPatternFiles={strong_hits} literalPatternFiles={literal_hits} sensitiveNameFiles={name_hits} noticePaths={notices} redistribution=NOT_CLEARED")
        require(strong_hits == 0 and name_hits == 0 and literal_hits == 0, "SENSITIVE_PATTERN_REVIEW")


if __name__ == "__main__":
    try:
        main()
    except ValueError as e:
        # Only fixed internal reason codes; arbitrary parser errors are redacted.
        reason = str(e)
        print("FORMAL_APK_AUDIT_FAILED reason=" + (reason if re.fullmatch(r"[A-Z_]+", reason) else "INVALID_DATA"))
        sys.exit(1)
    except Exception as e:
        print("FORMAL_APK_AUDIT_FAILED reason=" + type(e).__name__)
        sys.exit(1)
