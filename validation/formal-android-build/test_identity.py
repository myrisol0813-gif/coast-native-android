import unittest
from identity import Rejected, debug_config, package_fields, badging_fields

D = 'ab:' * 31 + 'ab'
REPORT = 'Variant: debug\nConfig: debug\nStore: /tmp/debug.keystore\nAlias: AndroidDebugKey\nSHA-256: ' + D + '\n----------\nVariant: release\nConfig: null\n'

class IdentityTest(unittest.TestCase):
    def test_report(self):
        store, alias, digest = debug_config(REPORT)
        self.assertEqual((str(store), alias, digest), ('/tmp/debug.keystore', 'AndroidDebugKey', 'ab'*32))
    def test_report_failures(self):
        for s in (REPORT+REPORT, REPORT.replace('Config: debug','Config: coastStable'), REPORT.replace('AndroidDebugKey','other'), REPORT.replace(D,'abc'), REPORT.replace('/tmp/debug.keystore','relative'), REPORT.replace('Store: /tmp/debug.keystore','Store: /tmp/a\nStore: /tmp/b')):
            with self.subTest():
                with self.assertRaises(Rejected): debug_config(s)
    def test_manifest(self):
        package_fields(['com.elementeracoast.app\n','153\n','0.1.151\n'])
        for x in (['other','153','0.1.151'], ['com.elementeracoast.app','152','0.1.151'], ['com.elementeracoast.app','153','0.1.150']):
            with self.assertRaises(Rejected): package_fields(x)
    def test_badging(self):
        good = "package: versionName='0.1.151' name='com.elementeracoast.app' versionCode='153' compileSdkVersion='34'"
        badging_fields(good)
        for x in (good+'\n'+good, good.replace("'153'","'152'"), good+" versionCode='153'", ''):
            with self.assertRaises(Rejected): badging_fields(x)

if __name__ == '__main__': unittest.main()
