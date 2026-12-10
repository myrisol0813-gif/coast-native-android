"""Inspect only the pinned cross-end synthetic V2 test archives.

The existing repository ERE applies to their decoded bytes, names and JSON
strings. A content pin is additional to (not a substitute for) strict parsing.
No fixture bytes, paths from archive data or matching values are printed.
"""
import base64
import hashlib
import io
import json
import pathlib
import re
import subprocess
import sys
import warnings
import zipfile

ROOT = pathlib.Path("app/src/test/resources")
FIXTURES = {
    "synthetic-web-modes.zip.b64": (
        "8cfe89f9ca49a90698417a14084e36b62466903e",
        ["self_portrait", "self_portrait_revisions", "self_portrait_revisions", "self_portrait_revisions"],
    ),
    "synthetic-web-portrait.zip.b64": (
        "59bfb6b4216bc490b1aebe0ace29bb993623e90c",
        ["self_portrait", "self_portrait_candidates", "self_portrait_candidates", "self_portrait_revisions"],
    ),
    "synthetic-web-notebook.zip.b64": (
        "cbf98ab5ef2435b58fbe5b0565b2d73a9e5d5cfd",
        ["notebook", "notebook", "notebook"],
    ),
}
MAX_ENCODED = 16 * 1024
MAX_ENTRY = 8192
MAX_TOTAL = 16384
HEX = re.compile(r"[0-9a-f]{64}")


class Rejected(ValueError):
    pass


def require(ok, code):
    if not ok:
        raise Rejected(code)


def digest(b):
    return hashlib.sha256(b).hexdigest()


def scan(b, pattern):
    p = subprocess.run(["grep", "-a", "-E", "-q", "--", pattern],
                       input=b, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
    require(p.returncode != 0, "credential_pattern")
    require(p.returncode == 1, "scanner_error")


def pairs(items):
    result = {}
    for key, value in items:
        require(key not in result, "duplicate_json_key")
        result[key] = value
    return result


def reject_constant(_):
    raise Rejected("invalid_json_constant")


def read_json(b, pattern):
    scan(b, pattern)
    value = json.loads(b.decode("utf-8"), object_pairs_hook=pairs,
                       parse_constant=reject_constant)
    # Inspect decoded JSON keys/values as well as raw JSON to catch escaped
    # credential-like content, without ever printing the data.
    def walk(v):
        if isinstance(v, str):
            scan(v.encode("utf-8"), pattern)
        elif isinstance(v, dict):
            for k, item in v.items():
                walk(k)
                walk(item)
        elif isinstance(v, list):
            for item in v:
                walk(item)
    walk(value)
    require(isinstance(value, dict), "json_object")
    return value


def inspect(encoded, kinds, pattern, pin=None):
    require(0 < len(encoded) <= MAX_ENCODED, "encoded_size")
    body = encoded[:-1] if encoded.endswith(b"\n") else encoded
    try:
        raw = base64.b64decode(body, validate=True)
    except ValueError:
        raise Rejected("invalid_base64") from None
    require(base64.b64encode(raw) == body, "noncanonical_base64")
    require(0 < len(raw) <= MAX_TOTAL, "archive_size")
    # The original fixtures use ZIP_STORED. Inspect the decoded archive itself
    # (including metadata) as well as every entry; no compressed opaque payload.
    scan(raw, pattern)
    notebook = kinds == ["notebook"] * 3
    record_count = 3 if notebook else 4
    entry_count = record_count + 1
    with zipfile.ZipFile(io.BytesIO(raw)) as archive:
        infos = archive.infolist()
        require(len(infos) == entry_count and not archive.comment, "entry_count_or_comment")
        names = [i.filename for i in infos]
        require(len(set(names)) == entry_count and names.count("manifest.json") == 1, "entry_names")
        require(sum(i.file_size for i in infos) <= MAX_TOTAL, "total_size")
        values, payloads = {}, {}
        for item in infos:
            require(item.filename == "manifest.json" or
                    re.fullmatch(r"objects/[0-9a-f]{64}", item.filename), "entry_path")
            require(not item.is_dir() and not item.extra and not item.comment and
                    not (item.flag_bits & ~0x808) and item.compress_type == zipfile.ZIP_STORED,
                    "entry_format")
            require(0 < item.file_size <= MAX_ENTRY and item.compress_size == item.file_size,
                    "entry_size")
            scan(item.filename.encode("ascii"), pattern)
            with archive.open(item) as entry:
                data = entry.read(MAX_ENTRY + 1)
                require(len(data) == item.file_size and entry.read(1) == b"", "entry_length")
            payloads[item.filename] = data
            values[item.filename] = read_json(data, pattern)
        require(archive.testzip() is None, "crc")
    m = values.pop("manifest.json")
    require(set(m) == {"format", "version", "workspace", "application_id", "exported_at",
                       "modules", "records", "objects"}, "manifest_fields")
    require(m["format"] == "elementera-coast-archive" and m["version"] == 2 and
            m["workspace"] == "backend", "manifest_format")
    require(isinstance(m["modules"], list) and len(m["modules"]) == (24 if notebook else 21) and
            isinstance(m["objects"], list) and len(m["objects"]) == record_count and
            isinstance(m["records"], list) and len(m["records"]) == record_count, "manifest_counts")
    referenced = set()
    for obj in m["objects"]:
        require(set(obj) == {"size", "chunks", "object_sha256"}, "object_fields")
        ident = obj["object_sha256"]
        require(isinstance(ident, str) and HEX.fullmatch(ident), "object_id")
        name = "objects/" + ident
        require(name in values and name not in referenced, "object_reference")
        data = payloads[name]
        chunk = digest(data)
        require(obj["size"] == len(data) and obj["chunks"] == [chunk], "object_chunk")
        require(digest(("coast-object-v2\n" + str(len(data)) + "\n" + chunk).encode()) == ident,
                "object_fingerprint")
        referenced.add(name)
    require(referenced == set(values), "object_set")
    record_refs = set()
    for r in m["records"]:
        require(r["module"] == ("notebook" if notebook else "self_portrait") and r["media_objects"] == [] and
                r["dependencies"] == [], "record_scope")
        record_refs.add("objects/" + r["record_object"])
    require(record_refs == referenced, "record_references")
    require(all(set(v) == {"kind", "data"} for v in values.values()) and
            sorted(v["kind"] for v in values.values()) == sorted(kinds), "record_kinds")
    if notebook:
        expected = {}
        for i, status in [(99, "pending"), (100, "discarded"), (101, "confirmed")]:
            ident = f"paper_{i:064x}"
            expected[ident] = {"id": ident, "seq": i, "volume": (i-1)//100+1,
                               "body": f"<exchange> {i}", "status": status, "version": 1,
                               "created_at": i, "resolved_at": None if i == 99 else i+100,
                               "model": "fixture/model", "conversation_id": "fixture",
                               "window_title": "Synthetic exchange", "surface": "main_chat",
                               "turn_id": f"t{i}", "user_variant_id": f"u{i}"}
        require(m["application_id"] == "com.elementeracoast.app" and
                {r["id"] for r in m["records"]} == set(expected), "notebook_ids")
        for r in m["records"]:
            require(values["objects/" + r["record_object"]]["data"] == expected[r["id"]], "notebook_exact_synthetic")
    if pin is not None:
        require(hashlib.sha1(f"blob {len(encoded)}\0".encode() + encoded).hexdigest() == pin,
                "fixture_pin")


def selftest(pattern, positive, kinds):
    def reject(case, function, reasons=None):
        try:
            function()
        except (Rejected, zipfile.BadZipFile, UnicodeError, KeyError, TypeError, ValueError):
            e = sys.exc_info()[1]
            if reasons is not None:
                require(isinstance(e, Rejected) and str(e) in reasons, "negative_reason_" + case)
            return
        raise Rejected("negative_accepted_" + case)
    # Construct credential-shaped synthetic strings at runtime so the test
    # source itself does not contain a credential-like literal.
    fake = "AK" + "IA" + "0" * 16
    reject("credential", lambda: scan(fake.encode(), pattern), {"credential_pattern"})
    escaped = ('{"x":"\\u0041' + fake[1:] + '"}').encode()
    reject("escaped_credential", lambda: read_json(escaped, pattern), {"credential_pattern"})
    reject("base64", lambda: inspect(b"not!base64", kinds, pattern), {"invalid_base64"})
    reject("size", lambda: inspect(b"A" * (MAX_ENCODED + 1), kinds, pattern), {"encoded_size"})
    raw = base64.b64decode(positive)
    reject("truncated", lambda: inspect(base64.b64encode(raw[:-22]), kinds, pattern))
    def rewrite(change):
        output = io.BytesIO()
        with zipfile.ZipFile(io.BytesIO(raw)) as source, zipfile.ZipFile(output, "w") as target:
            for name in source.namelist():
                target.writestr(name, source.read(name))
            change(target)
        return base64.b64encode(output.getvalue())
    with warnings.catch_warnings():
        warnings.simplefilter("ignore", UserWarning)
        reject("duplicate", lambda: inspect(rewrite(lambda z: z.writestr("manifest.json", b"{}")), kinds, pattern))
    reject("extra", lambda: inspect(rewrite(lambda z: z.writestr("../bad.json", b"{}")), kinds, pattern))
    def replace_manifest(content):
        result = io.BytesIO()
        with zipfile.ZipFile(io.BytesIO(raw)) as source, zipfile.ZipFile(result, "w") as target:
            for name in source.namelist():
                target.writestr(name, content if name == "manifest.json" else source.read(name))
        return base64.b64encode(result.getvalue())
    reject("archive_credential", lambda: inspect(replace_manifest(("{\"x\":\"" + fake + "\"}").encode()), kinds, pattern), {"credential_pattern"})
    reject("manifest", lambda: inspect(replace_manifest(b"{}"), kinds, pattern), {"manifest_fields"})
    reject("pin", lambda: inspect(positive, kinds, pattern, "0"*40), {"fixture_pin"})
    print("SYNTHETIC_ZIP_NEGATIVE_TESTS_OK cases=10")


def main():
    require(len(sys.argv) == 2, "argument_contract")
    pattern = sys.argv[1]
    for name, (pin, kinds) in FIXTURES.items():
        path = ROOT / name
        with path.open("rb") as f:
            encoded = f.read(MAX_ENCODED + 1)
        inspect(encoded, kinds, pattern, pin)
    name = next(iter(FIXTURES))
    selftest((pattern), (ROOT / name).read_bytes(), FIXTURES[name][1])
    print("SYNTHETIC_ZIP_HYGIENE_OK archives=3 jsonEntries=14")


if __name__ == "__main__":
    try:
        main()
    except Rejected as e:
        print("SYNTHETIC_ZIP_HYGIENE_REJECT reason=" + str(e))
        sys.exit(1)
    except Exception as e:
        print("SYNTHETIC_ZIP_HYGIENE_REJECT reason=" + type(e).__name__)
        sys.exit(1)
