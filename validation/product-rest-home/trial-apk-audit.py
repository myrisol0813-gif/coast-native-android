#!/usr/bin/env python3
"""Inspect the actual APK, not just the source manifest. No archive bytes emitted."""
import hashlib, json, re, subprocess, sys, zipfile
from pathlib import Path
import xml.etree.ElementTree as ET
from trial_signature import SignatureError, verify_apk

apk, abi, analyzer, signer, nm, readelf, expected_cert, temp, master_root, aapt, merge_report, verifier_classpath=sys.argv[1:]
package="com.elementeracoast.app.resthometrial"
ns="{http://schemas.android.com/apk/res/android}"
manifest=ET.fromstring(subprocess.check_output([analyzer,"manifest","print",apk]))
assert manifest.attrib["package"]==package
assert ns+"sharedUserId" not in manifest.attrib
sdk=manifest.find("uses-sdk")
assert sdk is not None and int(sdk.attrib[ns+"minSdkVersion"])>=26
permissions={x.attrib[ns+"name"] for x in manifest if x.tag.startswith("uses-permission")}
assert permissions <= {package+".DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION"}, "unexpected merged permissions"
app=manifest.find("application")
assert app is not None and app.attrib.get(ns+"allowBackup")=="false" and app.attrib.get(ns+"usesCleartextTraffic")=="false"
launcher="com.elementeracoast.app.feature.daily.resthome.OfflineTrialActivity"
# Android resolves component names relative to the APK's actual manifest
# package, not the Kotlin namespace. Do not map a wrong relative class to
# the expected launcher or silently ignore an unknown exported attribute.
component_types={"activity","activity-alias","provider","receiver","service"}
def canonical(name):
    assert name and re.fullmatch(r"[A-Za-z_$][A-Za-z0-9_.$]*|\.[A-Za-z_$][A-Za-z0-9_.$]*",name), "invalid component name"
    return package+name if name.startswith(".") else (package+"."+name if "." not in name else name)

def merge_sources(path, names):
    """Only emit fixed local source labels or Maven coordinates from merger report.
    Never emit file paths, whole manifest, intent extras or report bodies."""
    report=Path(path)
    if not report.is_file():
        print("OFFLINE_TRIAL_MERGE_SOURCES unavailable",flush=True)
        return
    relevant=set(names)|{"androidx.compose.ui.tooling.PreviewActivity","com.elementeracoast.app.MainActivity"}
    current=None; found=set()
    for line in report.read_text(errors="replace").splitlines():
        key=re.fullmatch(r"(activity|activity-alias|provider|receiver|service)#([A-Za-z0-9_.$]+)",line.strip())
        if key:
            current=(key.group(1),key.group(2)) if key.group(2) in relevant else None
            continue
        if line and not line[0].isspace() and not re.match(r"^(ADDED|MERGED|REJECTED|REMOVED|INJECTED|REPLACED)\b",line):
            current=None
        if current is None: continue
        match=re.match(r"^\s*(ADDED|MERGED|REJECTED|REMOVED|INJECTED|REPLACED)\b",line)
        if not match: continue
        coordinate=re.search(r"\[([A-Za-z0-9_.-]+:[A-Za-z0-9_.-]+:[A-Za-z0-9_.+-]+)\]",line)
        source=coordinate.group(1) if coordinate else (
            "trial-manifest" if "/src/offlineTrial/AndroidManifest.xml" in line else
            "main-manifest" if "/src/main/AndroidManifest.xml" in line else
            "other-manifest")
        found.add((current[0],current[1],match.group(1),source))
    for kind,name,decision,source in sorted(found):
        print("OFFLINE_TRIAL_MERGE_SOURCE type="+kind+" name="+name+" decision="+decision+" source="+source,flush=True)
    if not found:
        print("OFFLINE_TRIAL_MERGE_SOURCES no_matching_records",flush=True)

components=[]
for x in app:
    if x.tag not in component_types: continue
    raw=x.attrib.get(ns+"name")
    name=canonical(raw)
    attr=x.attrib.get(ns+"exported","absent")
    has_filter=x.find("intent-filter") is not None
    # With minSdk >= 26, the no-filter component default is non-exported.
    # Fail closed for an implicit export on filtered components, or any
    # unrecognized attribute representation. The launcher must be explicit.
    effective=attr if attr in {"true","false"} else ("false" if attr=="absent" and not has_filter else "unknown")
    print("OFFLINE_TRIAL_COMPONENT type="+x.tag+" name="+name+" exported="+attr+
          " effective="+effective+" filter="+str(has_filter).lower()+
          " enabled="+x.attrib.get(ns+"enabled","default"),flush=True)
    components.append((x,name,effective))
merge_sources(merge_report,[name for _,name,_ in components])
assert all(effective in {"true","false"} for _,_,effective in components), "ambiguous component exported attribute"
assert not any(name in {"com.elementeracoast.app.MainActivity",package+".MainActivity"} for _,name,_ in components), "production entry present"
assert not any(name=="androidx.compose.ui.tooling.PreviewActivity" for _,name,_ in components), "IDE preview entry present"
exported=[(x.tag,name) for x,name,effective in components if effective=="true"]
if exported!=[("activity",launcher)]:
    print("OFFLINE_TRIAL_EXPORT_REJECT reason=expected_exactly_one_launcher actual="+
          ",".join(kind+":"+name for kind,name in exported),flush=True)
    raise AssertionError("unexpected exported components")
for p in app.findall("provider"):
    assert p.attrib[ns+"authorities"].startswith(package+".") and p.attrib.get(ns+"exported")=="false"
activity=next(x for x,name,_ in components if x.tag=="activity" and name==launcher)
assert activity.attrib.get(ns+"exported")=="true" and activity.attrib.get(ns+"enabled","true")=="true"
filters=activity.findall("intent-filter")
assert len(filters)==1, "unexpected launcher filter count"
assert [x.attrib.get(ns+"name") for x in filters[0].findall("action")]==["android.intent.action.MAIN"]
assert [x.attrib.get(ns+"name") for x in filters[0].findall("category")]==["android.intent.category.LAUNCHER"]
assert not filters[0].findall("data"), "unexpected launcher data filter"
# Independent binary manifest badging: confirm Android tooling resolves the
# same launchable activity, not merely an XML name that looks similar.
badging=subprocess.check_output([aapt,"dump","badging",apk],text=True)
launchables=re.findall(r"^launchable-activity: name='([^']+)'",badging,re.M)
assert len(launchables)==1 and canonical(launchables[0])==launcher, "aapt launcher mismatch"
print("OFFLINE_TRIAL_ENTRY_ISOLATION_OK exported=1 launcher="+launcher+" aaptMatch=true",flush=True)
try:
    actual=verify_apk(signer,apk,expected_cert,verifier_classpath)
except SignatureError as e:
    print("OFFLINE_TRIAL_SIGNATURE_REJECT abi="+abi+" reason="+e.reason+
          (" "+e.detail if e.detail else ""),flush=True)
    raise
print("OFFLINE_TRIAL_SIGNATURE_OK abi="+abi+" signerCount=1 certificateSha256="+actual,flush=True)
# Real negative control: the independently built normal debug specimen is
# cryptographically valid but MUST NOT be accepted under the trial key.
normal=Path(temp)/"normal.apk"
assert normal.is_file(), "missing normal signing negative control"
try:
    verify_apk(signer,str(normal),expected_cert,verifier_classpath)
except SignatureError as e:
    if e.reason!="digest_mismatch":
        print("OFFLINE_TRIAL_NEGATIVE_CONTROL_REJECT reason="+e.reason,flush=True)
        raise
    print("OFFLINE_TRIAL_SIGNATURE_NEGATIVE_OK normalCertificateRejected=true "+e.detail,flush=True)
else:
    raise AssertionError("normal signing certificate equals trial certificate")
with zipfile.ZipFile(apk) as z:
    names=set(z.namelist())
    libs={x.split("/")[1] for x in names if x.startswith("lib/") and x.endswith(".so")}
    assert libs=={abi}, "unexpected APK ABI"
    library="lib/"+abi+"/libcoast_original_art.so"
    so=Path(temp)/("rest-home-"+abi+".so")
    so.write_bytes(z.read(library))
    header=subprocess.check_output([readelf,"-h",str(so)],text=True)
    assert ("AArch64" if abi=="arm64-v8a" else "Advanced Micro Devices X86-64") in header
    symbols=subprocess.check_output([nm,"-D","--defined-only",str(so)],text=True)
    for symbol in ("renderPng","lastRenderTimings","lastPanicSite"):
        assert re.search(r"Java_com_elementeracoast_app_feature_daily_resthome_NativeRaster_"+symbol+r"$",symbols,re.M)
    lock_path="assets/rest-home/masters/source-lock.json"
    raw=z.read(lock_path)
    assert raw==(Path(master_root)/"source-lock.json").read_bytes()
    lock=json.loads(raw)
    assert len(lock["files"])==69
    prefix="assets/rest-home/masters/"
    actual_masters={n[len(prefix):] for n in names if n.startswith(prefix) and not n.endswith("/")}
    assert actual_masters==set(lock["files"])|{"source-lock.json"}
    for path,expected in lock["files"].items():
        b=z.read(prefix+path)
        assert hashlib.sha1(("blob "+str(len(b))+"\0").encode()+b).hexdigest()==expected
    assert not any(n.startswith("assets/coast-embedding/") and n.endswith((".onnx","vocab.txt")) for n in names)
    for notice in ("assets/licenses/zhuque_fangsong_ofl.txt","assets/licenses/chill_huo_song_ofl.txt","assets/licenses/nano_old_song_terms.txt","assets/trial-notices/PixelifySans-OFL.txt","assets/trial-notices/MiniiChat-MIT.txt","assets/trial-notices/coast-AGPL.txt","assets/trial-notices/inventory.json"):
        assert notice in names, "notice missing"
    inventory=json.loads(z.read("assets/trial-notices/inventory.json"))
    assert sum(r["kind"]=="rust" for r in inventory)==98
    assert len({(r["kind"],r["component"]) for r in inventory})==len(inventory)
    toolchains=json.loads(z.read("assets/trial-notices/toolchain.json"))
    for record in [*inventory,*toolchains]:
        for item in record["evidence"]:
            path=item["path"]
            assert not path.startswith("/") and ".." not in Path(path).parts
            assert hashlib.sha256(z.read("assets/trial-notices/"+path)).hexdigest()==item["sha256"], "packaged notice hash mismatch"
    for row in inventory:
        if row["kind"]=="android":
            actual=[x for x in row["nativeInputs"] if x.split("/")[1]==abi]
            for x in actual:
                assert "lib/"+abi+"/"+Path(x).name in names, "declared native input missing from APK"
    print("OFFLINE_TRIAL_PACKAGED_LICENSE_INPUTS abi="+abi+" nativeLibraries="+
          ",".join(sorted(Path(x).name for x in names if x.startswith("lib/"+abi+"/") and x.endswith(".so")))+
          " noticeHashesVerified=true runtimeInputs="+str(sum(r["kind"]=="android" for r in inventory))+
          " rustTargetNormalInputs="+str(sum(r["scope"]=="target_normal_input" for r in inventory)),flush=True)
    # Enumerate actual assets and forbid private/credential-like payloads. Known
    # orbit UI and model NOTICE (not model weights) are preexisting public assets.
    allowed=("assets/rest-home/masters/","assets/licenses/","assets/trial-notices/","assets/orbit/","assets/coast-embedding/NOTICE.txt","assets/dexopt/")
    unknown=[n for n in names if n.startswith("assets/") and not n.endswith("/") and not n.startswith(allowed)]
    assert not unknown, "unexpected packaged asset category"
    assert not any(re.search(r"(^|/)(\.env[^/]*|[^/]+\.(jks|keystore|pem|key|db|sqlite|sqlite3|apk))$",n,re.I) for n in names)
    print("OFFLINE_TRIAL_APK_OK abi="+abi+" package="+package+" permissions="+str(len(permissions))+" exported=1 originalMasters=69 modelWeights=false signature=test-only noticeInventory="+str(len(inventory)))
    missing=[r for r in inventory if r["gaps"] or r["noticeFiles"]==0 or not r["license"] or r["license"]=="UNDECLARED"]
    print("OFFLINE_TRIAL_LICENSE_EVIDENCE unresolved="+str(len(missing))+" redistribution=NOT_CLEARED")
