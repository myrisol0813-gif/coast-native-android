"""Collect public original notices for the exact R31 runtime inventory.
No APK, workspace data, dependency resolution, or build is involved."""
import base64
import concurrent.futures
import gzip
import hashlib
import io
import json
import pathlib
import re
import subprocess
import sys
import tarfile
import tomllib
import urllib.request
import xml.etree.ElementTree as ET
import zipfile

INV = json.loads(pathlib.Path("scripts/ci/runtime-license-inventory.json").read_text())
MAX_DOWNLOAD = 80 * 1024 * 1024
MAX_NOTICE = 2 * 1024 * 1024
sha = lambda b: hashlib.sha256(b).hexdigest()
notice = re.compile(r"^(?:licen[cs]e|notice|copying|copyright|ofl|third.party.notices)(?:[._-].*)?$", re.I)
ident = re.compile(r"^[A-Za-z0-9_.+-]+$")

def fetch(url, expected=None):
    req = urllib.request.Request(url, headers={"User-Agent": "Elementera-Coast-license-audit/1.0"})
    with urllib.request.urlopen(req, timeout=40) as response:
        b = response.read(MAX_DOWNLOAD + 1)
    if not b or len(b) > MAX_DOWNLOAD or (expected and sha(b) != expected):
        raise ValueError("source_digest_or_size")
    return b

def github(path, blob):
    b = fetch("https://raw.githubusercontent.com/" + path)
    if hashlib.sha1(f"blob {len(b)}\0".encode() + b).hexdigest() != blob:
        raise ValueError("upstream_git_blob")
    return b

def note(name, b):
    if not b or len(b) > MAX_NOTICE:
        raise ValueError("notice_size")
    return (name, b.decode("utf-8-sig"))

def base(g, a, v):
    if not all(ident.fullmatch(x) for x in (g,a,v)):
        raise ValueError("component_id")
    host = "https://dl.google.com/dl/android/maven2/" if g.startswith(("androidx.", "com.android.")) else "https://repo.maven.apache.org/maven2/"
    return host + g.replace(".", "/") + "/" + a + "/" + v + "/" + a + "-" + v

def pom_terms(b, g, a, v):
    x = ET.fromstring(b)
    p = x.find("{*}parent")
    actual = (x.findtext("{*}groupId") or (p.findtext("{*}groupId") if p is not None else ""),
              x.findtext("{*}artifactId"),
              x.findtext("{*}version") or (p.findtext("{*}version") if p is not None else ""))
    if actual != (g,a,v):
        raise ValueError("pom_gav")
    terms = [(t.findtext("{*}name") or "", t.findtext("{*}url") or "")
             for t in x.findall("{*}licenses/{*}license")]
    return terms, p

def zip_notes(b, headers=False):
    result = []
    copyrights = set()
    with zipfile.ZipFile(io.BytesIO(b)) as z:
        for item in z.infolist():
            if item.is_dir():
                continue
            if notice.fullmatch(pathlib.PurePosixPath(item.filename).name):
                if item.file_size > MAX_NOTICE:
                    raise ValueError("notice_size")
                result.append(note(item.filename, z.read(item)))
            elif headers and item.filename.endswith((".java", ".kt", ".xml", ".kts")):
                with z.open(item) as f:
                    head = f.read(8192).decode("utf-8", errors="replace")
                # Preserve distinct original attribution lines in leading source headers.
                for line in head.splitlines()[:45]:
                    if re.search(r"\bcopyright\b", line, re.I) and re.match(r"^\s*(?://|/\*|\*|<!--|#)", line):
                        copyrights.add(line.strip())
    if copyrights:
        result.append(("original source copyright headers", "\n".join(sorted(copyrights))))
    return result

def android(x, delta=False):
    g,a,v = x["gav"].split(":")
    stem = base(g,a,v)
    pom = fetch(stem + ".pom", x["pomSha256"])
    terms, parent = pom_terms(pom,g,a,v)
    parent_info = ""
    for _ in range(4 if delta else 1):
        if terms or parent is None:
            break
        pg,pa,pv = (parent.findtext("{*}"+key) for key in ("groupId","artifactId","version"))
        b = fetch(base(pg,pa,pv)+".pom")
        terms,parent = pom_terms(b,pg,pa,pv)
        parent_info += f"; inherited via {pg}:{pa}:{pv} POM sha256={sha(b)}"
    empty = x["gav"] == "com.google.guava:listenablefuture:9999.0-empty-to-avoid-conflict-with-guava"
    if empty:
        if x["sourcesSha256"] != "-" or len(x["artifacts"]) != 1:
            raise ValueError("empty_placeholder_identity")
        description = " ".join((ET.fromstring(pom).findtext("{*}description") or "").split())
        if not all(term in description.lower() for term in ("empty", "conflict", "guava")):
            raise ValueError("empty_placeholder_pom")
        notes = []
    else:
        src = fetch(stem + "-sources.jar", x["sourcesSha256"])
        notes = zip_notes(src, True)
    for artifact in x["artifacts"]:
        if delta or artifact["noticeCount"] or empty:
            classifier = artifact["classifier"]
            suffix = "" if classifier == "none" else "-" + classifier
            if not ident.fullmatch(artifact["extension"]) or (suffix and not ident.fullmatch(classifier)):
                raise ValueError("artifact_id")
            content = fetch(stem + suffix + "." + artifact["extension"], artifact["sha256"])
            notes.extend(zip_notes(content))
            if empty:
                with zipfile.ZipFile(io.BytesIO(content)) as z:
                    metadata = [n for n in z.namelist() if not n.endswith("/")]
                    allowed = {"META-INF/MANIFEST.MF", "META-INF/maven/com.google.guava/listenablefuture/pom.xml",
                               "META-INF/maven/com.google.guava/listenablefuture/pom.properties"}
                    if not set(metadata) <= allowed:
                        raise ValueError("empty_placeholder_payload")
                parent_info += "; upstream POM description: " + description
                parent_info += "; exact JAR has metadata only, no class or other payload: " + ", ".join(sorted(metadata))
                print("EMPTY_LISTENABLEFUTURE_VERIFIED " + x["gav"] + " sha256=" + sha(content), flush=True)
    labels = " | ".join(f"{name} ({url})" for name,url in terms)
    is_apache = bool(terms) and all("apache" in (n+" "+u).lower() and "2" in (n+" "+u) for n,u in terms)
    is_onnx = x["gav"] == "com.microsoft.onnxruntime:onnxruntime-android:1.20.0"
    if is_apache:
        notes.append(("Apache-2.0 original Guava COPYING", APACHE))
    if is_onnx:
        for p in sorted(pathlib.Path("app/src/main/assets/licenses").glob("onnxruntime-1.20.0-*.txt")):
            notes.append(note(p.name,p.read_bytes()))
    # A POM declaration alone is not a substitute for the license text.
    unresolved = not terms or (not is_apache and not is_onnx and not any(not n.startswith("original source copyright") for n,_ in notes))
    if empty and not terms:
        # The conflict-resolution marker contains no program code. Guava itself
        # is checked independently, including its inherited license and notices.
        unresolved = False
        labels = "no explicit license declaration; metadata-only conflict marker"
    details = "POM: " + labels + parent_info + f"\nPOM sha256={x['pomSha256']}\nSources sha256={x['sourcesSha256']}"
    if delta:
        details += "\n" + "\n".join("Runtime artifact " + a["name"] + ":" + a["extension"] + " sha256=" + a["sha256"] for a in x["artifacts"])
        if not empty and not notes:
            unresolved = True
    return (x["gav"], details, notes, unresolved)

def rust(x):
    n,v = x["name"],x["version"]
    if not all(ident.fullmatch(t) for t in (n,v)):
        raise ValueError("crate_identity")
    b = fetch(f"https://static.crates.io/crates/{n}/{n}-{v}.crate", x["crateSha256"])
    notes = []
    with tarfile.open(fileobj=io.BytesIO(b), mode="r:gz") as z:
        root = f"{n}-{v}/"
        manifest = z.getmember(root+"Cargo.toml")
        m = z.extractfile(manifest).read(MAX_NOTICE+1)
        if sha(m) != x["manifestSha256"]:
            raise ValueError("cargo_manifest_digest")
        pkg = tomllib.loads(m.decode("utf-8"))["package"]
        if (pkg["name"],pkg["version"]) != (n,v):
            raise ValueError("cargo_identity")
        declared = pkg.get("license") or pkg.get("license-file") or ""
        for item in z.getmembers():
            if not item.isfile() or not item.name.startswith(root):
                continue
            relative = item.name[len(root):]
            if notice.fullmatch(pathlib.PurePosixPath(relative).name):
                if item.size > MAX_NOTICE:
                    raise ValueError("notice_size")
                notes.append(note(relative,z.extractfile(item).read(MAX_NOTICE+1)))
    if n == "jni-sys-macros" and v == "0.4.1":
        notes += [("v0.4.1 upstream LICENSE-MIT", MACRO_MIT),
                  ("v0.4.1 upstream LICENSE-APACHE", MACRO_APACHE)]
    return (f"{n}:{v}", f"Cargo declaration: {declared}\nCrate sha256={x['crateSha256']}\nCargo.toml sha256={x['manifestSha256']}", notes, not declared or not notes)

def collect(fn, rows):
    def one(x):
        label=x.get("gav") or x["name"]+":"+x["version"]
        try:
            return fn(x)
        except Exception as e:
            return (label,"Original source retrieval/parse failed: "+type(e).__name__,[],True)
    with concurrent.futures.ThreadPoolExecutor(max_workers=8) as pool:
        return list(pool.map(one,rows))

def main():
    global APACHE, MACRO_MIT, MACRO_APACHE
    APACHE=github("google/guava/v27.0/COPYING","d645695673349e3947e8e5ae42332d0ac3164cd7").decode("utf-8")
    delta = sys.argv[1:] == ["--android-delta"]
    if not delta:
        MACRO_MIT=github("jni-rs/jni-sys/v0.4.1/LICENSE-MIT","2008402b8a1299cf118ea38e02116bfcc72e53c3").decode("utf-8")
        MACRO_APACHE=github("jni-rs/jni-sys/v0.4.1/LICENSE-APACHE","8f71f43fee3f78649d238238cbde51e6d7055c82").decode("utf-8")
    blocks = {}
    lines = ["Elementera Coast: exact runtime source notice evidence",
             f"Resolved input: {INV['sourceCommit']} CI {INV['sourceRun']}/{INV['sourceJob']}",
             "Conservative inventory includes host/platform Rust packages; source evidence does not prove every object was linked.", ""]
    unknown=[]
    if delta:
        change = INV["androidDelta"]
        selected = [x for x in INV["android"] if x["gav"] in change["added"]]
        if len(selected) != len(change["added"]) or any(x["gav"] in change["removed"] for x in INV["android"]):
            raise ValueError("delta_inventory")
        lines.extend(["Current Android runtime: 88 artifacts. Prior bundled notice evidence remains applicable to unchanged components and Rust.",
                      "Superseded runtime coordinate (historical only): " + ", ".join(change["removed"]), ""])
        sections = [("Android delta", collect(lambda x: android(x, True), selected))]
    else:
        sections = [("Android", collect(android, INV["android"])), ("Rust", collect(rust, INV["rust"]))]
    for kind, rows in sections:
        lines.append(kind+" components")
        for label, details, notes, unresolved in rows:
            lines.extend(["",label,details])
            for name, text in notes:
                key=sha(text.encode("utf-8"))
                blocks.setdefault(key,text)
                lines.append(f"Notice {name}: SHA256 {key}")
            if unresolved:
                unknown.append(kind+" "+label)
                print("SOURCE_NOTICE_UNRESOLVED "+kind+" "+label,flush=True)
    lines.extend(["","Original notice text (deduplicated by UTF-8 SHA256)"])
    for key,text in sorted(blocks.items()):
        lines.extend(["",f"===== SHA256 {key} =====",text])
    lines.extend(["","Unresolved source notice evidence:",*unknown])
    output=("\n".join(lines)+"\n").encode("utf-8")
    # Only public upstream license documents are transported in this log, not
    # repository source, user data, APKs or environment values.
    pattern=pathlib.Path("scripts/ci/verify-native-structure.sh").read_text().split("secret_pattern='",1)[1].split("'\n",1)[0]
    scan=subprocess.run(["grep","-aEq","--",pattern],input=output,stdout=subprocess.DEVNULL,stderr=subprocess.DEVNULL)
    if scan.returncode != 1:
        raise ValueError("notice_output_screen")
    encoded=base64.b64encode(output if delta else gzip.compress(output,mtime=0)).decode("ascii")
    print(f"PUBLIC_NOTICE_RESULT bytes={len(output)} sha256={sha(output)} unresolved={len(unknown)} texts={len(blocks)}")
    for i in range(0,len(encoded),1800):
        print(f"PUBLIC_NOTICE_CHUNK {i//1800:05d} {encoded[i:i+1800]}")
    print("PUBLIC_NOTICE_END")
    if unknown:
        print("SOURCE_NOTICE_EVIDENCE_INCOMPLETE")
        if delta:
            raise SystemExit(1)

if __name__=="__main__":
    try:
        main()
    except Exception as e:
        print("SOURCE_NOTICE_COLLECTION_FAILED reason="+type(e).__name__)
        raise SystemExit(1)
