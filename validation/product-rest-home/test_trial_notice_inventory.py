import hashlib,io,tempfile,unittest,zipfile
from pathlib import Path
from trial_notice_inventory import group_artifacts,require_unique,verify_packaged_evidence

class InventoryTests(unittest.TestCase):
    def setUp(self):
        self.temp=tempfile.TemporaryDirectory();self.addCleanup(self.temp.cleanup)
        self.base=Path(self.temp.name)
    def row(self,filename,data,classifier='',directory='one',kind='jar'):
        p=self.base/directory/filename;p.parent.mkdir(parents=True,exist_ok=True);p.write_bytes(data)
        return '\t'.join(('g:a:1','a',kind,kind,classifier,str(p)))
    def test_identical_repeat(self):
        a=self.row('a.jar',b'a');b=self.row('a.jar',b'a',directory='two')
        groups=group_artifacts([a,b]);self.assertEqual(len(groups),1);self.assertEqual(groups[0][1][0]['occurrences'],2)
    def test_multiple_artifacts(self):
        a=self.row('a.jar',b'a');b=self.row('a-extra.jar',b'b','extra')
        groups=group_artifacts([a,b]);self.assertEqual(len(groups),1);self.assertEqual(len(groups[0][1]),2)
        self.assertEqual(len({x['sha256'] for x in groups[0][1]}),2)
    def test_conflict(self):
        a=self.row('a.jar',b'a');b=self.row('a.jar',b'b',directory='two')
        with self.assertRaisesRegex(ValueError,'conflicting_artifact'):group_artifacts([a,b])
    def test_duplicate_rust(self):
        a={'kind':'rust','component':'a@1'}
        with self.assertRaisesRegex(ValueError,'duplicate_component'):require_unique([a,a])
    def test_packaged_notice(self):
        raw=b'copyright notice';item={'path':'a/LICENSE','sha256':hashlib.sha256(raw).hexdigest()}
        a={'kind':'android','component':'g:a:1','evidence':[item],'nativeInputs':[], 'artifacts':[{'name':'a','type':'jar','extension':'jar','classifier':'','sha256':'1'*64,'occurrences':1,'evidence':[item],'nativeInputs':[]}]}
        for value in (raw,b'wrong',None):
            buf=io.BytesIO()
            with zipfile.ZipFile(buf,'w') as z:
                if value is not None:z.writestr('assets/trial-notices/a/LICENSE',value)
            with zipfile.ZipFile(buf) as z:
                if value==raw:verify_packaged_evidence(z,[a])
                else:
                    with self.assertRaisesRegex(ValueError,'packaged_notice_hash_mismatch'):verify_packaged_evidence(z,[a])
    def test_unbound_evidence(self):
        a={'kind':'android','component':'g:a:1','evidence':[],'nativeInputs':[],'artifacts':[{'name':'a','type':'jar','extension':'jar','classifier':'','sha256':'1'*64,'occurrences':1,'evidence':[{'path':'missing'}],'nativeInputs':[]}]}
        with zipfile.ZipFile(io.BytesIO(),'w') as z:
            with self.assertRaisesRegex(ValueError,'unbound_artifact_notice'):verify_packaged_evidence(z,[a])

if __name__=='__main__':unittest.main()
