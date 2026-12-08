#!/usr/bin/env python3
"""Build an actual dependency notice inventory; missing evidence stays visible.
Not a legal clearance or authorization to distribute the APK."""
import hashlib, io, json, os, re, shutil, subprocess, sys, zipfile
from pathlib import Path
import xml.etree.ElementTree as ET

root, out, listing, gradle_home = map(Path, sys.argv[1:])
target = out / "trial-notices"
if target.exists():
    shutil.rmtree(target)
target.mkdir(parents=True)
for source, name in [
    ("LICENSE","coast-AGPL.txt"), ("THIRD_PARTY_NOTICES.md","coast-third-party.md"),
    ("third_party/MiniiChat-LICENSE.txt","MiniiChat-MIT.txt"),
    ("third_party/PixelifySans-OFL.txt","PixelifySans-OFL.txt"),
]:
    shutil.copyfile(root / source, target / name)
records=[]
def is_notice(name):
    return re.match(r"(?i)^(licen[cs]e|copying|copyright|notice|unlicense)([._-].*)?$", Path(name).name) is not None
def copy_notice(folder,name,raw):
    if len(raw)>2_000_000 or not raw or b"\0" in raw:
        return False
    folder.mkdir(parents=True,exist_ok=True)
    safe=re.sub(r"[^a-zA-Z0-9._-]","_",Path(name).name)
    (folder/(hashlib.sha256(raw).hexdigest()[:12]+"-"+safe)).write_bytes(raw)
    return True
manifest=root/"app/build/rest-home-rust-work/Cargo.toml"
meta=json.loads(subprocess.check_output(["cargo","metadata","--locked","--offline","--format-version","1","--manifest-path",str(manifest)]))
for p in meta["packages"]:
    if p["source"] is None: continue
    assert p["source"]=="registry+https://github.com/rust-lang/crates.io-index"
    key=p["name"]+"@"+p["version"]
    folder=target/"rust"/key; base=Path(p["manifest_path"]).parent
    candidates=[x for x in base.iterdir() if x.is_file() and is_notice(x.name)]
    if p.get("license_file"):
        path=(base/p["license_file"]).resolve()
        if path.is_relative_to(base.resolve()) and path.is_file(): candidates.append(path)
    for sub in ("licenses","LICENSES"):
        directory=base/sub
        if directory.is_dir(): candidates.extend(x for x in directory.iterdir() if x.is_file())
    count=sum(copy_notice(folder,x.name,x.read_bytes()) for x in set(candidates))
    records.append({"kind":"rust","component":key,"license":p.get("license") or "UNDECLARED","noticeFiles":count})
assert len(records)==98
for line in listing.read_text().splitlines():
    coordinate,archive=line.split("\t",1)
    group,name,version=coordinate.split(":")
    key=coordinate.replace(":","@")
    folder=target/"android"/key
    licenses=set()
    poms=(gradle_home/"caches/modules-2/files-2.1"/group/name/version)
    for pom in poms.glob("*/*.pom"):
        try:
            tree=ET.parse(pom)
            for lic in tree.findall(".//{*}licenses/{*}license"):
                label=lic.findtext("{*}name") or lic.findtext("{*}url")
                if label: licenses.add(label)
        except ET.ParseError:
            pass
    count=0
    try:
        with zipfile.ZipFile(archive) as z:
            for f in z.infolist():
                if not f.is_dir() and f.file_size<=2_000_000 and is_notice(f.filename):
                    count+=copy_notice(folder,f.filename,z.read(f))
                elif not f.is_dir() and f.filename.endswith(".jar") and f.file_size<=50_000_000:
                    with zipfile.ZipFile(io.BytesIO(z.read(f))) as jar:
                        for sub in jar.infolist():
                            if not sub.is_dir() and sub.file_size<=2_000_000 and is_notice(sub.filename):
                                count+=copy_notice(folder,sub.filename,jar.read(sub))
    except zipfile.BadZipFile:
        pass
    records.append({"kind":"android","component":coordinate,"license":sorted(licenses),"noticeFiles":count})
(target/"inventory.json").write_text(json.dumps(records,indent=2,ensure_ascii=False)+"\n")
(target/"SCOPE.txt").write_text("Validation inventory only; no redistribution approval. Original masters restricted to owner trial. Corresponding source: https://github.com/myrisol0813-gif/coast-native-android ; exact candidate recorded in CI. No model weights included in the offline trial. Review all license choices, source/notice obligations and missing license text before any handoff.\n")
for kind in ("rust","android"):
    subset=[p for p in records if p["kind"]==kind]
    print("OFFLINE_TRIAL_NOTICE_INVENTORY kind=%s packages=%d missingText=%d missingDeclaration=%d"%(kind,len(subset),sum(p["noticeFiles"]==0 for p in subset),sum(not p["license"] or p["license"]=="UNDECLARED" for p in subset)))
