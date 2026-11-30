"""Offline recovery contracts. No previous inference or tensor-row experiment repeated."""
import hashlib,importlib.util,json,pathlib,tempfile,unittest
from unittest.mock import patch
p=pathlib.Path(__file__).with_name('e5-recovery.py');spec=importlib.util.spec_from_file_location('recovery',p);module=importlib.util.module_from_spec(spec);spec.loader.exec_module(module)
class Response:
 def __init__(self,data,status,headers):self.data=data;self.status=status;self.headers=headers;self.reads=0
 def __enter__(self):return self
 def __exit__(self,*args):pass
 def read(self,size):self.reads+=1;v=self.data[:size];self.data=self.data[size:];return v
class Recovery(unittest.TestCase):
 def setUp(self):self.temp=tempfile.TemporaryDirectory();self.addCleanup(self.temp.cleanup);self.path=pathlib.Path(self.temp.name)/'asset'
 def test_git_blob_identity_is_not_plain_sha1(self):
  self.path.write_bytes(b'config');item={'size':6,'blobId':hashlib.sha1(b'blob 6\0config').hexdigest()}
  self.assertTrue(module.verify(self.path,item));item['blobId']=hashlib.sha1(b'config').hexdigest();self.assertFalse(module.verify(self.path,item))
 def test_lfs_checks_full_sha_and_size(self):
  self.path.write_bytes(b'tensor');item={'size':6,'lfs':{'sha256':hashlib.sha256(b'tensor').hexdigest()}}
  self.assertTrue(module.verify(self.path,item));self.path.write_bytes(b'tens0r');self.assertFalse(module.verify(self.path,item))
 def test_large_ignored_range_rejected_without_read(self):
  response=Response(b'',200,{'Content-Length':str(2000000)})
  with patch.object(module.urllib.request,'urlopen',return_value=response):
   with self.assertRaisesRegex(RuntimeError,'RANGE_IGNORED'):module.download('https://example.test/pin',self.path,2000000)
  self.assertEqual(response.reads,0);self.assertFalse(self.path.exists())
 def test_resumes_only_missing_suffix_and_checks_total(self):
  self.path.with_name('asset.part').write_bytes(b'abc');response=Response(b'def',206,{'Content-Range':'bytes 3-5/6','Content-Length':'3'})
  with patch.object(module.urllib.request,'urlopen',return_value=response) as opening:
   module.download('https://example.test/pin',self.path,6)
  self.assertEqual(opening.call_args.args[0].get_header('Range'),'bytes=3-5');self.assertEqual(self.path.read_bytes(),b'abcdef')
 def test_wrong_total_preserves_partial_and_reads_nothing(self):
  partial=self.path.with_name('asset.part');partial.write_bytes(b'abc');response=Response(b'def',206,{'Content-Range':'bytes 3-5/99','Content-Length':'3'})
  with patch.object(module.urllib.request,'urlopen',return_value=response):
   with self.assertRaisesRegex(RuntimeError,'CONTENT_RANGE'):module.download('https://example.test/pin',self.path,6)
  self.assertEqual(response.reads,0);self.assertEqual(partial.read_bytes(),b'abc')
 def test_frozen_case_ids_unique_and_languages_covered(self):
  cases=json.loads(p.with_name('e5-recovery-cases.json').read_text());self.assertEqual(len(cases['queries']),12);self.assertEqual(len({q['id'] for q in cases['queries']}),12)
  docs={d['id'] for d in cases['documents']};self.assertTrue(all(q['expected'] in docs for q in cases['queries']));self.assertEqual({q['language'] for q in cases['queries']},{'ar','en'})
if __name__=='__main__':unittest.main(verbosity=2)
