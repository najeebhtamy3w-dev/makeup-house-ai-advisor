"""Network-forbidden protocol checks; no artifact downloads or build acceptance."""
import hashlib
import importlib.util
import io
from pathlib import Path
import unittest
import urllib.error
from unittest.mock import patch

spec=importlib.util.spec_from_file_location('gradle_mirror_probe',Path(__file__).with_name('gradle-central-recovery.py'))
probe=importlib.util.module_from_spec(spec);spec.loader.exec_module(probe)
class Response:
 def __init__(self,data=b'pom',status=200,headers=None):self.body=io.BytesIO(data);self.status=status;self.headers=headers if headers is not None else {'Content-Length':str(len(data))};self.calls=0;self.closed=False
 def getcode(self):return self.status
 def read(self,n):self.calls+=1;return self.body.read(n)
 def close(self):self.closed=True
class Opener:
 def __init__(self,response):self.response=response;self.requests=[]
 def open(self,request,timeout):self.requests.append(request);return self.response
class Protocol(unittest.TestCase):
 def test_only_fixed_mirror_release_paths_and_suffixes_can_be_requested(self):
  opener=Opener(Response());reader=probe.Reader(opener)
  for path,suffix in [('https://repo.maven.apache.org/maven2/x.pom',''),('../x.pom',''),(probe.PATHS[0],'.jar')]:
   with self.assertRaises(probe.ProbeError):reader.read(path,suffix)
  self.assertEqual(opener.requests,[])
 def test_oversize_compression_missinglength_and_wrongstatus_reject_before_body(self):
  for response in [Response(headers={'Content-Length':str(probe.MAX_POM+1)}),Response(headers={}),Response(headers={'Content-Length':'3','Content-Encoding':'gzip'}),Response(status=206)]:
   reader=probe.Reader(Opener(response))
   with self.assertRaises(probe.ProbeError):reader.read(probe.PATHS[0])
   self.assertEqual(response.calls,0);self.assertTrue(response.closed)
 def test_head_does_not_consume_response_body(self):
  response=Response();opener=Opener(response);reader=probe.Reader(opener)
  self.assertEqual(reader.read(probe.PATHS[0],method='HEAD'),b'');self.assertEqual(response.calls,0);self.assertEqual(reader.bytes,0)
  self.assertEqual(opener.requests[0].full_url,probe.MIRROR+probe.PATHS[0]);self.assertEqual(opener.requests[0].method,'HEAD')
 def test_rate_limit_never_reads_or_retries_error_body(self):
  class NoRead(io.BytesIO):
   def read(self,*args):raise AssertionError('429 body consumed')
  class RateLimit:
   def __init__(self):self.calls=0
   def open(self,request,timeout):self.calls+=1;raise urllib.error.HTTPError(request.full_url,429,'limit',{'Retry-After':'120'},NoRead())
  opener=RateLimit();reader=probe.Reader(opener)
  with self.assertRaises(probe.RateLimited):reader.read(probe.PATHS[0])
  self.assertEqual(opener.calls,1);self.assertEqual(reader.bytes,0);self.assertEqual(reader.records[0]['retry_after'],'120')
 def test_request_totalbody_and_wall_caps(self):
  reader=probe.Reader(Opener(Response()));reader.requests=32
  with self.assertRaises(probe.ProbeError):reader.read(probe.PATHS[0])
  reader.requests=0;reader.bytes=probe.MAX_TOTAL
  with self.assertRaises(probe.ProbeError):reader.read(probe.PATHS[0])
  reader.deadline=0
  with self.assertRaises(probe.ProbeError):reader.read(probe.PATHS[0])
 def test_truncated_body_and_checksum_mismatch_are_explicit(self):
  reader=probe.Reader(Opener(Response(b'aa',headers={'Content-Length':'3'})))
  with self.assertRaisesRegex(probe.ProbeError,'TRUNCATED'):reader.read(probe.PATHS[0])
  self.assertEqual(probe.checksum(b'A'*64,'sha256'),'a'*64)
  with self.assertRaises(probe.ProbeError):probe.checksum(b'not checksum','sha256')
 def test_coordinates_and_entity_safety(self):
  path=probe.PATHS[0];body=b'<project><groupId>org.jetbrains.kotlin</groupId><artifactId>kotlin-stdlib</artifactId><version>2.2.0</version></project>'
  self.assertTrue(probe.pom_identity(body,path)['literal_coordinates_match'])
  with self.assertRaises(probe.ProbeError):probe.pom_identity(body.replace(b'kotlin-stdlib',b'wrong'),path)
  with self.assertRaises(probe.ProbeError):probe.pom_identity(b'<!DOCTYPE project><project/>',path)
 def test_checksum_fallback_and_independent_status_are_not_conflated(self):
  body=b'<project><groupId>org.jetbrains.kotlin</groupId><artifactId>kotlin-stdlib</artifactId><version>2.2.0</version></project>'
  class FixtureReader:
   def __init__(self):self.artifacts=[]
   def read(self,path,suffix='',method='GET'):
    if method=='HEAD':return b''
    return None if suffix=='.sha256' else (hashlib.sha1(body).hexdigest().encode() if suffix else body)
  with patch.object(probe,'PATHS',[probe.PATHS[0]]):
   result=probe.run(FixtureReader(),None)
   self.assertEqual(result[0]['mirror_checksum_algorithm'],'sha1');self.assertEqual(result[0]['independent_checksum_status'],'NOT_PROVIDED')
   with self.assertRaisesRegex(probe.ProbeError,'INDEPENDENT_PIN_MISMATCH'):probe.run(FixtureReader(),None,{probe.PATHS[0]:'0'*64})

if __name__=='__main__':
 with patch.object(probe.urllib.request.OpenerDirector,'open',side_effect=AssertionError('NETWORK_FORBIDDEN_IN_TESTS')):unittest.main(verbosity=2)
