"""No raw SDK, signing report, certificate or credential output."""
import hashlib
import pathlib
import re
import subprocess
import sys


class Rejected(ValueError):
    pass


def require(ok, reason):
    if not ok:
        raise Rejected(reason)


def debug_config(report):
    blocks = re.split(r'^Variant:\s*([^\r\n]+)\s*$', report, flags=re.M)
    matches = [blocks[i+1] for i in range(1, len(blocks), 2) if blocks[i].strip() == 'debug']
    require(len(matches) == 1, 'debug_variant_count')
    fields = {}
    for key in ('Config', 'Store', 'Alias', 'SHA-256'):
        values = re.findall(r'^' + re.escape(key) + r':[ \t]*([^\r\n]*)$', matches[0], re.M)
        require(len(values) == 1 and bool(values[0].strip()), 'debug_report_fields')
        fields[key] = values[0].strip()
    require(fields['Config'] == 'debug' and fields['Alias'].lower() == 'androiddebugkey', 'debug_config_identity')
    store = pathlib.Path(fields['Store'])
    require(store.is_absolute(), 'debug_store_path')
    digest = fields['SHA-256'].replace(':', '').lower()
    require(re.fullmatch(r'[0-9a-f]{64}', digest), 'debug_report_digest')
    return store, fields['Alias'], digest


def package_fields(values):
    require(tuple(v.strip() for v in values) == ('com.elementeracoast.app', '153', '0.1.151'), 'package_version')


def badging_fields(raw):
    lines = [line for line in raw.splitlines() if line.startswith('package:')]
    require(len(lines) == 1, 'badging_package_count')
    fields = []
    for key in ('name', 'versionCode', 'versionName'):
        values = re.findall(r'(?:^|\s)' + key + r"='([^']*)'(?=\s|$)", lines[0])
        require(len(values) == 1, 'badging_fields')
        fields.append(values[0])
    package_fields(fields)


def export_expected(report, target):
    store, alias, digest = debug_config(report)
    require(store.is_file() and not target.exists(), 'debug_store_missing_or_destination_exists')
    r = subprocess.run(['keytool', '-exportcert', '-keystore', str(store), '-storepass', 'android', '-alias', alias, '-file', str(target)], capture_output=True, check=False)
    require(r.returncode == 0 and target.is_file(), 'debug_der_export')
    require(hashlib.sha256(target.read_bytes()).hexdigest() == digest, 'debug_der_report_mismatch')


def read(path):
    return pathlib.Path(path).read_text(encoding='utf-8', errors='strict')


def main():
    mode, *args = sys.argv[1:]
    if mode == 'report':
        export_expected(read(args[0]), pathlib.Path(args[1]))
        print('FORMAL_EXPECTED_DEBUG_CERT_OK source=gradle_debug_signing_report_and_independent_der')
    elif mode == 'package':
        package_fields([read(p) for p in args])
        print('FORMAL_MANIFEST_IDENTITY_OK versionCode=153 versionName=0.1.151')
    elif mode == 'badging':
        badging_fields(read(args[0]))
        print('FORMAL_BADGING_IDENTITY_OK')
    else:
        raise Rejected('mode_contract')


if __name__ == '__main__':
    try:
        main()
    except Rejected as e:
        print('FORMAL_IDENTITY_REJECT reason=' + str(e))
        sys.exit(1)
    except Exception:
        print('FORMAL_IDENTITY_REJECT reason=identity_input_error')
        sys.exit(1)
