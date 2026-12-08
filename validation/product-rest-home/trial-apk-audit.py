#!/usr/bin/env python3
"""Inspect the actual APK, not just the source manifest. No archive bytes emitted."""
import hashlib, json, re, subprocess, sys, zipfile
from pathlib import Path
import xml.etree.ElementTree as ET

apk, abi, analyzer, signer, nm, readelf, expected_cert, temp, master_root=sys.argv[1:]
package="com.elementeracoast.app.resthometrial"
ns="{http://schemas.android.com/apk/res/android}"
manifest=ET.fromstring(subprocess.check_output([analyzer,"manifest","print",apk]))
assert manifest.attrib["package"]==package
assert ns+"sharedUserId" not in manifest.attrib
permissions={x.attrib[ns+"name"] for x in manifest if x.tag.startswith("uses-permission")}
assert permissions <= {package+".DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION"}, "unexpected merged permissions"
app=manifest.find("application")
assert app is not None and app.attrib.get(ns+"allowBackup")=="false" and app.attrib.get(ns+"usesCleartextTraffic")=="false"
launcher="com.elementeracoast.app.feature.daily.resthome.OfflineTrialActivity"
assert not any(x.attrib.get(ns+"name")=="com.elementeracoast.app.MainActivity" for x in app)
exported=[x.attrib.get(ns+"name") for x in app if x.tag in {"activity","activity-alias","provider","receiver","service"} and x.attrib.get(ns+"exported")=="true"]
assert exported==[launcher], "unexpected exported components"
for p in app.findall("provider"):
    assert p.attrib[ns+"authorities"].startswith(package+".") and p.attrib.get(ns+"exported")=="false"
activity=app.find("activity")
assert activity is not None and activity.attrib[ns+"name"]==launcher
assert activity.find("intent-filter/action").attrib[ns+"name"]=="android.intent.action.MAIN"
cert=subprocess.check_output([signer,"verify","--print-certs",apk],text=True)
actual=re.search(r"Signer #1 certificate SHA-256 digest: ([a-fA-F0-9]+)",cert)
assert actual and actual.group(1).lower()==expected_cert.lower() and "Signer #2" not in cert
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
    # Enumerate actual assets and forbid private/credential-like payloads. Known
    # orbit UI and model NOTICE (not model weights) are preexisting public assets.
    allowed=("assets/rest-home/masters/","assets/licenses/","assets/trial-notices/","assets/orbit/","assets/coast-embedding/NOTICE.txt","assets/dexopt/")
    unknown=[n for n in names if n.startswith("assets/") and not n.endswith("/") and not n.startswith(allowed)]
    assert not unknown, "unexpected packaged asset category"
    assert not any(re.search(r"(^|/)(\.env[^/]*|[^/]+\.(jks|keystore|pem|key|db|sqlite|sqlite3|apk))$",n,re.I) for n in names)
    print("OFFLINE_TRIAL_APK_OK abi="+abi+" package="+package+" permissions="+str(len(permissions))+" exported=1 originalMasters=69 modelWeights=false signature=test-only noticeInventory="+str(len(inventory)))
    missing=[r for r in inventory if r["noticeFiles"]==0 or not r["license"] or r["license"]=="UNDECLARED"]
    print("OFFLINE_TRIAL_LICENSE_EVIDENCE unresolved="+str(len(missing))+" redistribution=NOT_CLEARED")
