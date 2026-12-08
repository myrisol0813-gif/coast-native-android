#!/usr/bin/env python3
"""Version-specific evidence for the offline trial. No clearance by template.
Only public, exact-version Maven evidence; never inspect credentials or user data."""
import concurrent.futures, hashlib, io, json, re, shutil, subprocess, sys, zipfile
from pathlib import Path
import urllib.request, urllib.error
import xml.etree.ElementTree as ET
from trial_notice_inventory import group_artifacts, require_unique

root, out, listing, gradle_home = map(Path, sys.argv[1:5])
abi=sys.argv[5]
rust_target={"x86_64":"x86_64-linux-android","arm64-v8a":"aarch64-linux-android"}[abi]
target=out/"trial-notices"
if target.exists(): shutil.rmtree(target)
target.mkdir(parents=True)
evidence_root=root/"validation/product-rest-home/license-evidence"
download_root=root/"app/build/offline-trial-license-downloads"
download_root.mkdir(parents=True,exist_ok=True)
records=[]
def sha(raw): return hashlib.sha256(raw).hexdigest()
def git_blob(raw): return hashlib.sha1(("blob "+str(len(raw))+"\0").encode()+raw).hexdigest()
def is_notice(name):
    return re.fullmatch(r"(?i)(?:(?:licen[cs]e|licen[cs]es|copying|copyright|notice|unlicense|third[-_ ]?party[-_ ]?(?:notices?|licen[cs]es?))(?:[._ -].*)?|AL2\.0|LGPL2\.1|DEPENDENCIES)",Path(name).name) is not None
def put(folder,name,raw,origin,kind):
    if not raw or len(raw)>2_000_000 or b"\0" in raw: return None
    folder.mkdir(parents=True,exist_ok=True)
    safe=re.sub(r"[^a-zA-Z0-9._-]","_",Path(name).name)
    dest=folder/(sha(raw)[:16]+"-"+safe)
    dest.write_bytes(raw)
    return {"path":str(dest.relative_to(target)), "sha256":sha(raw),"origin":origin,"kind":kind}
def append(items,item):
    if item and item not in items: items.append(item)
def pinned(path,blob):
    raw=(evidence_root/path).read_bytes()
    assert git_blob(raw)==blob, "pinned notice source mismatch"
    return raw
apache=pinned("Apache-2.0.txt","e454a52586f29b8ce8a6799163eac1f875e9ac01")
for source,name in [("LICENSE","coast-AGPL.txt"),("THIRD_PARTY_NOTICES.md","coast-third-party.md"),
                    ("third_party/MiniiChat-LICENSE.txt","MiniiChat-MIT.txt"),("third_party/PixelifySans-OFL.txt","PixelifySans-OFL.txt")]:
    shutil.copyfile(root/source,target/name)
(target/"Apache-2.0-reference.txt").write_bytes(apache)
# This common license text is explicitly a reference, NOT a component NOTICE.
apache_ref={"path":"Apache-2.0-reference.txt","sha256":sha(apache),"kind":"shared_license_text",
            "origin":"https://github.com/androidx/androidx/blob/dcfa035a961fd1daabb7dcccf97d77fa2a006abf/LICENSE.txt"}

manifest=root/"app/build/rest-home-rust-work/Cargo.toml"
def metadata(extra):
    return json.loads(subprocess.check_output(["cargo","metadata","--locked","--offline","--format-version","1",
                           "--manifest-path",str(manifest),*extra]))
meta=metadata([])
platform=metadata(["--filter-platform",rust_target])
# Normal target dependency graph, excluding proc-macro host nodes. This is
# conservative input evidence, not proof that every object survives linking.
nodes={n["id"]:n for n in platform["resolve"]["nodes"]}
packages={p["id"]:p for p in platform["packages"]}
normal=set()
def visit(node):
    if node in normal: return
    p=packages[node]
    if any("proc-macro" in t["kind"] for t in p["targets"]): return
    normal.add(node)
    for d in nodes[node]["deps"]:
        if any(k["kind"] is None for k in d["dep_kinds"]): visit(d["pkg"])
visit(platform["resolve"]["root"])
for p in meta["packages"]:
    if p["source"] is None: continue
    assert p["source"]=="registry+https://github.com/rust-lang/crates.io-index"
    key=p["name"]+"@"+p["version"]; folder=target/"rust"/key
    directory=Path(p["manifest_path"]).parent; ev=[]
    candidates=[x for x in directory.iterdir() if x.is_file() and is_notice(x.name)]
    if p.get("license_file"):
        q=(directory/p["license_file"]).resolve()
        if q.is_relative_to(directory.resolve()) and q.is_file(): candidates.append(q)
    for sub in ("licenses","LICENSES"):
        d=directory/sub
        if d.is_dir(): candidates.extend(x for x in d.rglob("*") if x.is_file())
    for q in sorted(set(candidates)):
        append(ev,put(folder,q.name,q.read_bytes(),"crate:"+key+"/"+str(q.relative_to(directory)),"component_notice"))
    declaration=p.get("license") or "UNDECLARED"
    gaps=[]
    if not ev: gaps.append("component_text_missing")
    if declaration=="UNDECLARED": gaps.append("declaration_missing")
    records.append({"kind":"rust","component":key,"scope":"target_normal_input" if p["id"] in normal else "other_locked_host_or_platform_input",
                    "license":declaration,"noticeFiles":len(ev),"evidence":ev,"gaps":gaps,
                    "source":"https://crates.io/crates/"+p["name"]+"/"+p["version"]})
require_unique(records)
assert len(records)==98
print("OFFLINE_TRIAL_RUST_IDENTITIES_OK count="+str(len(records)),flush=True)

def fetch_public(url,limit):
    # No redirects to arbitrary hosts, no credentials, no dynamic versions.
    key=hashlib.sha256(url.encode()).hexdigest()
    path=download_root/key
    if path.is_file():
        raw=path.read_bytes()
        if 0<len(raw)<=limit:return raw
    try:
        req=urllib.request.Request(url,headers={"User-Agent":"Coast-trial-license-audit/1.0"})
        with urllib.request.urlopen(req,timeout=12) as response:
            from urllib.parse import urlparse
            final=urlparse(response.geturl())
            if final.scheme!="https" or final.hostname not in {"dl.google.com","repo.maven.apache.org"}:return None
            raw=response.read(limit+1)
        if not raw or len(raw)>limit:return None
        path.write_bytes(raw)
        return raw
    except (OSError,ValueError): return None

def archive_evidence(raw,folder,origin,ev,source_archive=False):
    copyrights=set(); native=set(); counts={"classes":0,"resources":0}
    def inspect(z,prefix="",nested=False):
        for f in z.infolist():
            if f.is_dir():continue
            name=f.filename
            if name.endswith(".class"):counts["classes"]+=1
            if name.startswith("res/"):counts["resources"]+=1
            if name.endswith(".so") and name.startswith(("jni/","lib/")):native.add(name)
            if f.file_size<=2_000_000 and is_notice(name):
                append(ev,put(folder,Path(name).name,z.read(f),origin+"!"+prefix+name,"component_notice"))
            elif not nested and name.endswith(".jar") and f.file_size<=50_000_000:
                try:
                    with zipfile.ZipFile(io.BytesIO(z.read(f))) as jar:inspect(jar,name+"!",True)
                except zipfile.BadZipFile:pass
            elif source_archive and name.endswith((".java",".kt",".kts",".c",".cpp",".h",".rs")):
                with z.open(f) as stream: leading=stream.read(8192).decode("utf-8",errors="replace")
                # Exact version's leading source comment; do not copy arbitrary code.
                m=re.match(r"\s*(/\*[\s\S]*?\*/|(?://[^\n]*(?:\n|$))+)",leading)
                if m and re.search(r"(?i)\bcopyright\b|SPDX-License-Identifier",m.group(1)):
                    copyrights.add(m.group(1))
    try:
        with zipfile.ZipFile(io.BytesIO(raw)) as z:inspect(z)
    except zipfile.BadZipFile:return counts,sorted(native)
    if copyrights:
        append(ev,put(folder,"source-copyright-headers.txt",("\n\n".join(sorted(copyrights))+"\n").encode(),
                      origin+" (distinct leading source comments)","component_source_headers"))
    return counts,sorted(native)

def android_row(grouped):
    coordinate,inputs=grouped
    group,name,version=coordinate.split(":")
    folder=target/"android"/coordinate.replace(":","@")
    ev=[]; licenses=[]; gaps=[]; artifacts=[]; native=set()
    counts={"classes":0,"resources":0}
    for artifact in inputs:
        raw=artifact["file"].read_bytes()
        if sha(raw)!=artifact["sha256"]:raise ValueError("artifact_changed component="+coordinate)
        artifact_evidence=[]
        origin="resolved:"+coordinate+":"+artifact["name"]+":"+artifact["type"]+":"+artifact["extension"]+":"+artifact["classifier"]+":sha256="+artifact["sha256"]
        # Component metadata is fetched once below; each archive retains its own provenance.
        ac,an=archive_evidence(raw,folder,origin,artifact_evidence)
        for item in artifact_evidence:append(ev,item)
        native.update(an)
        for key in counts:counts[key]+=ac[key]
        artifacts.append({**{k:v for k,v in artifact.items() if k!="file"},
                          "archiveEntries":ac,"nativeInputs":an,"evidence":artifact_evidence})
    # Request exact POM/sources even if Gradle used module metadata and never cached a POM.
    host="https://dl.google.com/dl/android/maven2/" if group.startswith(("androidx.","com.android.")) else "https://repo.maven.apache.org/maven2/"
    prefix=host+group.replace(".","/")+"/"+name+"/"+version+"/"+name+"-"+version
    pom_url=prefix+".pom"
    pom=fetch_public(pom_url,2_000_000)
    if pom is None:
        cached=sorted((gradle_home/"caches/modules-2/files-2.1"/group/name/version).glob("*/*.pom"))
        if len(cached)==1:
            pom=cached[0].read_bytes();pom_url="resolved-cache:"+coordinate
    pom_digest=None
    if pom:
        try:
            tree=ET.fromstring(pom)
            parent=tree.find("{*}parent")
            def field(key):
                return tree.findtext("{*}"+key) or (parent.findtext("{*}"+key) if parent is not None else None)
            if field("groupId")==group and tree.findtext("{*}artifactId")==name and field("version")==version:
                pom_digest=sha(pom)
                for lic in tree.findall("{*}licenses/{*}license"):
                    label=lic.findtext("{*}name") or ""
                    url=lic.findtext("{*}url") or ""
                    if label or url:licenses.append({"name":label,"url":url})
                append(ev,put(folder,"version.pom",pom,pom_url,"component_metadata"))
            else:gaps.append("pom_identity_unverified")
        except ET.ParseError:gaps.append("pom_parse")
    else:gaps.append("pom_unavailable")
    src_url=prefix+"-sources.jar"; src=fetch_public(src_url,64_000_000)
    src_digest=sha(src) if src else None
    if src:archive_evidence(src,folder,src_url,ev,True)
    else:gaps.append("sources_unavailable")
    # The precise ONNX version has native transitive code. Keep full official
    # release notices, not only the unrelated embedding model NOTICE.
    if coordinate=="com.microsoft.onnxruntime:onnxruntime-android:1.20.0":
        for p,blob in [("LICENSE","48bc6bb4996ac924359e8e28b9ae88970e5ed3fc"),
                       ("ThirdPartyNotices.txt","6a11f414361bdab073199488d946c69461d93f94")]:
            append(ev,put(folder,p,pinned("onnxruntime-1.20.0/"+p,blob),
                "https://github.com/microsoft/onnxruntime/blob/c4fb724e810bb496165b9015c77f402727392933/"+p,"component_notice"))
    # Only link shared Apache text when this exact POM declares it. This does
    # not count as a component notice or as proof all upstream notices exist.
    if any("apache" in x["name"].lower() and ("2.0" in x["name"] or "2.0" in x["url"]) for x in licenses):
        append(ev,dict(apache_ref))
    component=[x for x in ev if x["kind"]=="component_notice"]
    headers=[x for x in ev if x["kind"]=="component_source_headers"]
    if not licenses:gaps.append("declaration_missing")
    if not component:gaps.append("component_notice_missing")
    if not component and not headers:gaps.append("copyright_evidence_missing")
    return {"kind":"android","component":coordinate,"scope":"resolved_runtime_packaging_input",
            "license":[x["name"] or x["url"] for x in licenses],"licenseDeclarations":licenses,
            "noticeFiles":len(component),"sourceHeaders":len(headers),"evidence":ev,"gaps":sorted(set(gaps)),
            "artifacts":artifacts,"archiveEntries":counts,"nativeInputs":sorted(native),
            "pomSource":pom_url,"pomSha256":pom_digest,"sourceArchive":src_url if src else None,"sourceArchiveSha256":src_digest}

lines=listing.read_text().splitlines()
groups=group_artifacts(lines)
assert sum(a["occurrences"] for _,items in groups for a in items)==len(lines), "artifact input accounting"
print("OFFLINE_TRIAL_ARTIFACT_GROUPS abi="+abi+" rows="+str(len(lines))+" coordinates="+str(len(groups))+
      " distinctArtifacts="+str(sum(len(items) for _,items in groups)),flush=True)
for coordinate,items in groups:
    if len(items)>1 or sum(a["occurrences"] for a in items)>1:
        print("OFFLINE_TRIAL_ARTIFACT_GROUP component="+coordinate+" rows="+str(sum(a["occurrences"] for a in items))+
              " artifacts="+str(len(items)),flush=True)
        for a in items:
            print("OFFLINE_TRIAL_ARTIFACT_ID component="+coordinate+" name="+a["name"]+" type="+a["type"]+
                  " extension="+a["extension"]+" classifier="+(a["classifier"] or "none")+" filename="+a["filename"]+
                  " sha256="+a["sha256"]+" occurrences="+str(a["occurrences"]),flush=True)
with concurrent.futures.ThreadPoolExecutor(max_workers=8) as pool:
    records.extend(pool.map(android_row,groups))
require_unique(records)
# Toolchain runtime notices separately, not misclassified as app dependencies.
toolchains=[]
sysroot=Path(subprocess.check_output(["rustc","--print","sysroot"],text=True).strip())
ndk=Path(__import__("os").environ["ANDROID_HOME"])/"ndk/27.2.12479018"
for label,directory in (("rust-stdlib",sysroot/"share/doc/rust"),("ndk-runtime",ndk)):
    ev=[]
    if directory.is_dir():
        for q in sorted(directory.iterdir()):
            if q.is_file() and is_notice(q.name):
                append(ev,put(target/"toolchain"/label,q.name,q.read_bytes(),label+"/"+q.name,"toolchain_notice"))
    toolchains.append({"component":label,"evidence":ev,"scope":"runtime_linkage_review","gaps":[] if ev else ["runtime_notice_missing"]})
(target/"toolchain.json").write_text(json.dumps(toolchains,indent=2)+"\n")
(target/"inventory.json").write_text(json.dumps(records,indent=2,ensure_ascii=False)+"\n")
(target/"SCOPE.txt").write_text("Validation evidence only; redistribution NOT_CLEARED. Original masters restricted to owner trial; no third-party/public rights inferred. Corresponding source repository: https://github.com/myrisol0813-gif/coast-native-android ; exact candidate and build inputs recorded in CI. No model weights included; ONNX Runtime library notices are included separately. Resolved runtime and normal target graph are conservative packaging/linkage inputs, not proof every class/object survives packaging. Host/proc-macro/other-platform Rust dependencies remain inventoried separately. Shared license text is not component notice. Review every unresolved record, actual packaged native inputs, license selections, AGPL corresponding source/build scripts and notice obligations before handoff.\n")
for kind in ("rust","android"):
    subset=[p for p in records if p["kind"]==kind]
    print("OFFLINE_TRIAL_NOTICE_INVENTORY kind=%s packages=%d missingText=%d missingDeclaration=%d"%(kind,len(subset),sum(p["noticeFiles"]==0 for p in subset),sum(not p["license"] or p["license"]=="UNDECLARED" for p in subset)))
    for p in subset:
        print("OFFLINE_TRIAL_LICENSE_COMPONENT abi="+abi+" kind="+kind+" component="+p["component"]+" scope="+p["scope"]+
              " noticeFiles="+str(p["noticeFiles"])+" sourceHeaders="+str(p.get("sourceHeaders",0))+
              " gaps="+(",".join(p["gaps"]) or "none"))
for p in toolchains:print("OFFLINE_TRIAL_TOOLCHAIN_NOTICE component="+p["component"]+" files="+str(len(p["evidence"]))+" gaps="+(",".join(p["gaps"]) or "none"))
