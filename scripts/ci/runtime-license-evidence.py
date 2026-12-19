"""Inventory real release inputs and exact upstream evidence, not a license clearance.
Public component names and digests only. Do not print source files, paths or APK bytes.
"""
import concurrent.futures
import hashlib
import io
import json
import os
import pathlib
import re
import urllib.request
import xml.etree.ElementTree as ET
import zipfile

root = pathlib.Path(os.environ['RUNNER_TEMP'])
sha = lambda b: hashlib.sha256(b).hexdigest()
safe = re.compile(r'^[A-Za-z0-9_.+:-]+$')
notice = re.compile(r'(^|/)(?:licen[cs]e|notice|copying|copyright|third.party.notices|ofl)(?:[._-][^/]*)?$', re.I)

def check_name(s):
    if not safe.fullmatch(s):
        raise ValueError('UNEXPECTED_PUBLIC_COMPONENT_ID')
    return s

def archive_evidence(b):
    with zipfile.ZipFile(io.BytesIO(b)) as z:
        names = z.namelist()
        texts = sorted((n, sha(z.read(n))) for n in names if notice.search(n) and not n.endswith('/'))
        # The source archive itself is evidence, even when headers rather than files carry notices.
        return len(texts), sha(json.dumps(texts, separators=(',', ':')).encode())

def fetch(url, limit):
    try:
        req = urllib.request.Request(url, headers={'User-Agent': 'Elementera-Coast-license-evidence/1.0'})
        with urllib.request.urlopen(req, timeout=20) as response:
            b = response.read(limit + 1)
        return b if 0 < len(b) <= limit else None
    except Exception:
        return None

groups = {}
rows = (root / 'runtime-artifacts.tsv').read_text().splitlines()
for row in rows:
    group, artifact, version, name, kind, extension, classifier, path = row.split('\t')
    gav = ':'.join(check_name(v) for v in (group, artifact, version))
    identity = ':'.join(check_name(v) for v in (name, kind, extension, classifier or 'none'))
    b = pathlib.Path(path).read_bytes()
    digest = sha(b)
    notices, notice_digest = archive_evidence(b)
    g = groups.setdefault(gav, {})
    evidence = (digest, notices, notice_digest)
    if identity in g and g[identity] != evidence:
        raise ValueError('ANDROID_ARTIFACT_IDENTITY_CONFLICT')
    g[identity] = evidence

def android(item):
    gav, artifacts = item
    group, artifact, version = gav.split(':')
    base = ('https://dl.google.com/dl/android/maven2/' if group.startswith(('androidx.', 'com.android.')) else 'https://repo.maven.apache.org/maven2/')
    stem = base + group.replace('.', '/') + '/' + artifact + '/' + version + '/' + artifact + '-' + version
    pom = fetch(stem + '.pom', 2_000_000)
    sources = fetch(stem + '-sources.jar', 40_000_000)
    licenses = None
    if pom:
        try:
            xml = ET.fromstring(pom)
            parent = xml.find('{*}parent')
            actual = (xml.findtext('{*}groupId') or (parent.findtext('{*}groupId') if parent is not None else None),
                      xml.findtext('{*}artifactId'),
                      xml.findtext('{*}version') or (parent.findtext('{*}version') if parent is not None else None))
            if actual == (group, artifact, version):
                licenses = len(xml.findall('{*}licenses/{*}license'))
        except ET.ParseError:
            pass
    if licenses:
        declarations = [(x.findtext('{*}name') or '', x.findtext('{*}url') or '') for x in xml.findall('{*}licenses/{*}license')]
        # These are upstream public POM fields; JSON escapes line breaks.
        print('ANDROID_POM_LICENSE ' + gav + ' ' + json.dumps(declarations, ensure_ascii=True), flush=True)
    src_count, src_notice_digest = archive_evidence(sources) if sources else (0, '-')
    art = ';'.join(f'{k}:{v[0]}:noticeCount={v[1]}:noticeDigest={v[2]}' for k,v in sorted(artifacts.items()))
    return (gav, licenses, src_count, 'ANDROID_LICENSE_EVIDENCE ' + gav +
            f' pomSha256={sha(pom) if pom else "-"} pomLicenseCount={licenses if licenses is not None else "unverified"} sourcesSha256={sha(sources) if sources else "-"} sourceNoticeCount={src_count} sourceNoticeDigest={src_notice_digest} artifacts={art}')

missing = []
with concurrent.futures.ThreadPoolExecutor(max_workers=8) as pool:
    for gav, lic, src_count, line in pool.map(android, sorted(groups.items())):
        print(line, flush=True)
        if not lic or not src_count:
            missing.append(gav)
print(f'ANDROID_RUNTIME_INVENTORY rows={len(rows)} coordinates={len(groups)} distinctArtifacts={sum(map(len,groups.values()))} missingPomOrSourceNotice={len(missing)}')


print('RUNTIME_EVIDENCE_COMPLETE redistribution=NOT_CLEARED')
