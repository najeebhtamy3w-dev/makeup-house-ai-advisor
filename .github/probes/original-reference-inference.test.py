"""Prepared-reference safety contracts only; no dependencies, weights or model calls."""
import hashlib,importlib.util,json,pathlib,tempfile,unittest
from unittest.mock import patch
p=pathlib.Path(__file__).with_name('original-reference-inference.py');s=importlib.util.spec_from_file_location('original_reference',p);m=importlib.util.module_from_spec(s);s.loader.exec_module(m)
class Response:
 def __init__(self,data,status,headers):self.data=data;self.status=status;self.headers=headers;self.reads=0
 def __enter__(self):return self
 def __exit__(self,*args):pass
 def read(self,n):self.reads+=1;out=self.data[:n];self.data=self.data[n:];return out
class PreparedReference(unittest.TestCase):
 def setUp(self):
  self.temp=tempfile.TemporaryDirectory();self.addCleanup(self.temp.cleanup);root=pathlib.Path(self.temp.name)
  self.cache=root/'cache';self.cache.mkdir();self.output=root/'out'
  self.old_cache,self.old_output=m.CACHE,m.OUTPUT;m.CACHE=self.cache;m.OUTPUT=self.output
  self.addCleanup(lambda:setattr(m,'CACHE',self.old_cache));self.addCleanup(lambda:setattr(m,'OUTPUT',self.old_output))
  self.item={'file':'model.safetensors','bytes':6,'recorded_lfs_sha256':hashlib.sha256(b'abcdef').hexdigest(),'git_blob':None}
 def test_only_two_unchanged_nonthinking_requests_are_selected(self):
  selected,_,_=m.frozen_cases();self.assertEqual(tuple(r['id'] for r in selected),m.RESPONSE_IDS);self.assertTrue(all(not r['thinking'] and r['n_predict']==2048 for r in selected))
 def test_valid_cached_asset_causes_zero_download(self):
  (self.cache/'model.safetensors').write_bytes(b'abcdef')
  with patch.object(m.urllib.request,'urlopen',side_effect=AssertionError('NETWORK_FORBIDDEN')):
   result=m.missing_asset(self.item)
  self.assertTrue(result['reused']);self.assertEqual(result['downloaded_bytes'],0)
 def test_invalid_existing_asset_is_preserved_not_overwritten(self):
  path=self.cache/'model.safetensors';path.write_bytes(b'abcxyz')
  with patch.object(m.urllib.request,'urlopen',side_effect=AssertionError('NETWORK_FORBIDDEN')):
   with self.assertRaisesRegex(RuntimeError,'INVALID_CACHED'):m.missing_asset(self.item)
  self.assertEqual(path.read_bytes(),b'abcxyz')
 def test_resumed_download_requests_only_missing_suffix(self):
  (self.cache/'model.safetensors.part').write_bytes(b'abc');response=Response(b'def',206,{'Content-Range':'bytes 3-5/6','Content-Length':'3'})
  with patch.object(m.urllib.request,'urlopen',return_value=response) as opened:result=m.missing_asset(self.item)
  self.assertEqual(opened.call_args.args[0].get_header('Range'),'bytes=3-5');self.assertEqual(result['downloaded_bytes'],3);self.assertEqual((self.cache/'model.safetensors').read_bytes(),b'abcdef')
 def test_ignored_resume_range_is_rejected_without_body_read(self):
  partial=self.cache/'model.safetensors.part';partial.write_bytes(b'abc');response=Response(b'abcdef',200,{'Content-Length':'6'})
  with patch.object(m.urllib.request,'urlopen',return_value=response):
   with self.assertRaisesRegex(RuntimeError,'RANGE_IGNORED'):m.missing_asset(self.item)
  self.assertEqual(response.reads,0);self.assertEqual(partial.read_bytes(),b'abc')
 def test_weights_require_both_preflight_and_exact_template_before_download(self):
  def passed(name,status):
   if name=='template-check.json':raise RuntimeError('REQUIRED_TEMPLATE_NOT_PASSED')
   return {'status':status}
  with patch.object(m,'memory_check',return_value={}),patch.object(m,'require_report',side_effect=passed),patch.object(m,'missing_asset',side_effect=AssertionError('NO_WEIGHT_DOWNLOAD')):
   with self.assertRaisesRegex(RuntimeError,'TEMPLATE'):m.prepare_assets(True)
 def test_resource_check_refuses_unsafe_ram_before_transfer(self):
  config=m.METADATA/'original-config.json';original_read=pathlib.Path.read_text
  def read(path,*args,**kwargs):
   if str(path)=='/proc/meminfo':return 'MemAvailable:        1024 kB\n'
   return original_read(path,*args,**kwargs)
  with patch.object(pathlib.Path,'read_text',read),patch.object(m.urllib.request,'urlopen',side_effect=AssertionError('NO_TRANSFER')):
   with self.assertRaisesRegex(RuntimeError,'MEMORY_ESTIMATE_UNSAFE'):m.memory_check()
  report=json.loads((self.output/'resource-check.json').read_text());self.assertFalse(report['f32_fallback_allowed'])
 def test_atomic_report_does_not_leave_partial_json(self):
  m.save('progress.json',{'phase':'generation'});self.assertEqual(json.loads((self.output/'progress.json').read_text())['phase'],'generation');self.assertFalse((self.output/'progress.json.tmp').exists())
if __name__=='__main__':unittest.main(verbosity=2)
