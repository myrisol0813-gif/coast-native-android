"""Verify exact upstream notice bytes reached the actual normal APK."""
import hashlib
import pathlib
import sys
import zipfile

expected = {
    'runtime-third-party-notices.txt': 'e2d0372817759a69eb438b076101f712f5f238d8',
    'coast-agpl-3.0.txt': '0c97efd25b5974b974ed9a8a18207bc4f55bb338',
    'pixelify_sans_ofl.txt': '6aa5bfbae9e8654b83e5fff942b9540830403022',
    'chill_huo_song_ofl.txt': 'e0230000abcd90b444e5089a63d50d57f95febbf',
    'onnxruntime-1.20.0-LICENSE.txt': '48bc6bb4996ac924359e8e28b9ae88970e5ed3fc',
    'onnxruntime-1.20.0-ThirdPartyNotices.txt': '6a11f414361bdab073199488d946c69461d93f94',
    'nano_old_song_v1.3_terms.txt': '67924dbbbaf9dda20f8bfb65d970a7b9f9dc1734',
    'MiniiChat-LICENSE.txt': '47466f0aa3dc11bd1836aa088ca1e43701e47a44',
}
root = pathlib.Path('app/src/main/assets/licenses')
with zipfile.ZipFile(sys.argv[1]) as apk:
    for name, digest in expected.items():
        source = (root / name).read_bytes()
        assert hashlib.sha1(f'blob {len(source)}\0'.encode() + source).hexdigest() == digest, 'NOTICE_SOURCE_BLOB'
        assert apk.read('assets/licenses/' + name) == source, 'NOTICE_APK_BYTES'
    assert apk.read('assets/licenses/zhuque_fangsong_ofl.txt') == (root / 'zhuque_fangsong_ofl.txt').read_bytes()
print('BUNDLED_NOTICE_BYTES_OK exactNew=8 existingZhuque=1 redistribution=NOT_CLEARED')
