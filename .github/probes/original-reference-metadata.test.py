"""Offline metadata-stage boundaries; never invokes weights, dependencies or model code."""
import hashlib,importlib.util,pathlib,unittest
from unittest.mock import patch
p=pathlib.Path(__file__).with_name('original-reference-metadata.py');s=importlib.util.spec_from_file_location('original_metadata',p);m=importlib.util.module_from_spec(s);s.loader.exec_module(m)
class Response:
 def __init__(self,body,headers=None,status=200):self.body=body;self.headers=headers or {};self.status=status;self.reads=0
 def __enter__(self):return self
 def __exit__(self,*args):pass
 def read(self,n):self.reads+=1;out=self.body[:n];self.body=self.body[n:];return out
class Metadata(unittest.TestCase):
 def test_weight_and_large_tokenizer_body_are_never_allowlisted(self):
  self.assertNotIn('model.safetensors',m.SMALL_FILES);self.assertNotIn('tokenizer.json',m.SMALL_FILES)
  self.assertTrue(all(not n.endswith('.safetensors') for n in m.SMALL_FILES))
 def test_declared_oversize_rejected_before_body_read(self):
  r=Response(b'forbidden',{'Content-Length':'9999999'})
  with patch.object(m.urllib.request,'urlopen',return_value=r):
   with self.assertRaisesRegex(RuntimeError,'BODY_NOT_READ'):m.bounded_get('https://example.test/config',8)
  self.assertEqual(r.reads,0)
 def test_undeclared_body_limit_and_truncation_rejected(self):
  for r,error in [(Response(b'123456789'), 'BYTE_CAP'),(Response(b'abc',{'Content-Length':'4'}),'TRUNCATED')]:
   with self.subTest(error=error),patch.object(m.urllib.request,'urlopen',return_value=r):
    with self.assertRaisesRegex(RuntimeError,error):m.bounded_get('https://example.test/config',8)
 def test_compression_or_non_success_rejected_without_read(self):
  for r in [Response(b'x',{'Content-Encoding':'gzip'}),Response(b'x',status=206)]:
   with patch.object(m.urllib.request,'urlopen',return_value=r):
    with self.assertRaisesRegex(RuntimeError,'INVALID_METADATA'):m.bounded_get('https://example.test/config',8)
   self.assertEqual(r.reads,0)
 def test_small_original_files_need_actual_git_blob_or_lfs_identity(self):
  data=b'config';item={'size':6,'blobId':hashlib.sha1(b'blob 6\0config').hexdigest()};m.identity(data,item)
  with self.assertRaisesRegex(RuntimeError,'GIT_BLOB'):m.identity(b'c0nfig',item)
  m.identity(data,{'size':6,'lfs':{'sha256':hashlib.sha256(data).hexdigest()}})
 def test_non_https_never_opens(self):
  with patch.object(m.urllib.request,'urlopen',side_effect=AssertionError('NO_NETWORK')):
   with self.assertRaisesRegex(RuntimeError,'HTTPS_REQUIRED'):m.bounded_get('http://example.test/config',8)
if __name__=='__main__':unittest.main(verbosity=2)
