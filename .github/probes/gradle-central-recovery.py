#!/usr/bin/env python3
"""Bounded CI-only probe of Google-documented Maven Central mirror; never builds."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import time
import urllib.error
import urllib.request
import xml.etree.ElementTree as ET

MIRROR='https://maven-central.storage-download.googleapis.com/maven2/'
DOC='https://docs.cloud.google.com/docs/buildpacks/java'
FAILED_RUN=46429223534
# Exact immutable release paths recovered from failed job141884176000; no version changes.
PATHS=[
 'org/jetbrains/kotlin/kotlin-stdlib/2.2.0/kotlin-stdlib-2.2.0.pom',
 'org/apache/httpcomponents/httpmime/4.5.6/httpmime-4.5.6.pom',
 'commons-io/commons-io/2.16.1/commons-io-2.16.1.pom',
 'org/ow2/asm/asm/9.8/asm-9.8.pom',
 'org/bouncycastle/bcpkix-jdk18on/1.79/bcpkix-jdk18on-1.79.pom',
 'com/google/protobuf/protobuf-java/3.25.5/protobuf-java-3.25.5.pom',
 'com/google/code/gson/gson/2.11.0/gson-2.11.0.pom',
 'com/google/guava/guava/33.3.1-jre/guava-33.3.1-jre.pom',
]
MAX_POM=65536
MAX_TOTAL=8*MAX_POM+8*2*256

class ProbeError(Exception):pass
class RateLimited(ProbeError):pass
class NoRedirect(urllib.request.HTTPRedirectHandler):
 def redirect_request(self,request,fp,code,msg,headers,newurl):return None

def valid_path(path):
 if path not in PATHS:raise ProbeError('UNLISTED_ARTIFACT_PATH')
 return path

class Reader:
 def __init__(self,opener=None):
  self.opener=opener or urllib.request.build_opener(NoRedirect())
  self.requests=0;self.bytes=0;self.records=[];self.artifacts=[];self.deadline=time.monotonic()+180
 def read(self,path,suffix='',method='GET'):
  valid_path(path)
  if suffix not in ('','.sha256','.sha1') or method not in ('GET','HEAD'):raise ProbeError('REQUEST_CONTRACT')
  if self.requests>=32 or time.monotonic()>=self.deadline:raise ProbeError('REQUEST_OR_WALL_CAP')
  self.requests+=1
  request=urllib.request.Request(MIRROR+path+suffix,method=method,headers={'Accept-Encoding':'identity','User-Agent':'MakeupHouse-Gradle-Central-Recovery/1.0'})
  try:response=self.opener.open(request,timeout=min(20,max(.1,self.deadline-time.monotonic())))
  except urllib.error.HTTPError as error:
   status=error.code;retry=error.headers.get('Retry-After','')[:160];error.close()
   self.records.append({'path':path+suffix,'method':method,'status':status,'body_read':False,'retry_after':retry})
   if status==429:raise RateLimited('MIRROR_429_NO_RETRY_RETRY_AFTER_RECORDED') from None
   if status==404 and suffix:return None
   raise ProbeError('HTTP_'+str(status)+'_BODY_NOT_READ') from None
  try:
   if response.getcode()!=200:raise ProbeError('HTTP_STATUS_BODY_NOT_READ')
   if response.headers.get('Content-Encoding','identity').lower()!='identity':raise ProbeError('ENCODING_BODY_NOT_READ')
   length=response.headers.get('Content-Length','')
   if not re.fullmatch(r'\d+',length):raise ProbeError('CONTENT_LENGTH_REQUIRED_BODY_NOT_READ')
   length=int(length);cap=MAX_POM if not suffix else 256
   if length<1 or length>cap or self.bytes+length>MAX_TOTAL:raise ProbeError('RESPONSE_OR_TOTAL_BODY_CAP')
   record={'path':path+suffix,'method':method,'status':200,'content_length':length,'etag':response.headers.get('ETag','')[:160]}
   if method=='HEAD':
    record['body_read']=False;self.records.append(record);return b''
   data=bytearray()
   while len(data)<length:
    if time.monotonic()>=self.deadline:raise ProbeError('READ_WALL_CAP')
    chunk=response.read(min(8192,length-len(data)))
    self.bytes+=len(chunk)
    if not chunk:raise ProbeError('TRUNCATED_BODY')
    if len(data)+len(chunk)>length or self.bytes>MAX_TOTAL:raise ProbeError('BODY_LIMIT_EXCEEDED')
    data.extend(chunk)
   record['body_read']=True;record['sha256']=hashlib.sha256(data).hexdigest();self.records.append(record)
   return bytes(data)
  finally:response.close()

def checksum(data,algorithm):
 if data is None:return None
 # Sonatype-style checksum files may contain a trailing filename; no arbitrary text accepted.
 text=data.decode('ascii').strip();wanted=64 if algorithm=='sha256' else 40
 match=re.fullmatch(r'([0-9a-fA-F]{'+str(wanted)+r'})(?:\s+\*?[A-Za-z0-9_.-]+)?',text)
 if not match:raise ProbeError('INVALID_MIRROR_CHECKSUM')
 return match[1].lower()

def pom_identity(data,path):
 if b'<!DOCTYPE' in data.upper() or b'<!ENTITY' in data.upper():raise ProbeError('POM_EXTERNAL_OR_INTERNAL_ENTITY_NOT_ALLOWED')
 root=ET.fromstring(data)
 if root.tag not in ('project','{http://maven.apache.org/POM/4.0.0}project'):raise ProbeError('NOT_A_MAVEN_PROJECT')
 ns='{http://maven.apache.org/POM/4.0.0}' if root.tag.startswith('{') else ''
 def value(name):
  item=root.find(ns+name)
  if item is None:item=root.find(ns+'parent/'+ns+name)
  return item.text.strip() if item is not None and item.text else ''
 parts=path.split('/');expected={'groupId':'.'.join(parts[:-3]),'artifactId':parts[-3],'version':parts[-2]}
 actual={key:value(key) for key in expected}
 if actual['artifactId']!=expected['artifactId']:raise ProbeError('POM_ARTIFACT_ID_MISMATCH')
 complete=all(actual[key]==expected[key] for key in expected)
 if any(actual[key] and '${' not in actual[key] and actual[key]!=expected[key] for key in ('groupId','version')):raise ProbeError('POM_LITERAL_COORDINATE_MISMATCH')
 return {'declared':actual,'expected':expected,'literal_coordinates_match':complete}

def run(reader,output,trusted=None):
 trusted=trusted or {};results=reader.artifacts
 for path in PATHS:
  reader.read(path,method='HEAD')
  body=reader.read(path)
  identity=pom_identity(body,path)
  mirror_sha=checksum(reader.read(path,'.sha256'),'sha256');algorithm='sha256'
  if mirror_sha is None:
   mirror_sha=checksum(reader.read(path,'.sha1'),'sha1');algorithm='sha1'
  if mirror_sha is None:raise ProbeError('MIRROR_CHECKSUM_UNAVAILABLE')
  actual=hashlib.new(algorithm,body).hexdigest()
  if actual!=mirror_sha:raise ProbeError('MIRROR_CHECKSUM_MISMATCH')
  sha256=hashlib.sha256(body).hexdigest();independent=trusted.get(path)
  if independent is not None and independent!=sha256:raise ProbeError('INDEPENDENT_PIN_MISMATCH')
  if output is not None:(output/path.split('/')[-1]).write_bytes(body)
  results.append({'path':path,'bytes':len(body),'sha256':sha256,'pom_identity':identity,
                  'mirror_checksum_algorithm':algorithm,'mirror_checksum_match':True,
                  'checksum_provenance':'same Google-hosted mirror; consistency check, not independent publisher authenticity',
                  'independent_checksum_status':'MATCHED_PREEXISTING_TRUSTED_PIN' if independent else 'NOT_PROVIDED'})
 return results

def main():
 parser=argparse.ArgumentParser(description=__doc__);parser.add_argument('--validate-only',action='store_true');parser.add_argument('--output',default='artifacts/gradle-central-recovery');parser.add_argument('--trusted-checksums-json',type=Path);args=parser.parse_args()
 if args.validate_only:
  for path in PATHS:valid_path(path)
  print(json.dumps({'fixed_release_poms':len(PATHS),'max_pom_bytes':MAX_POM,'max_body_bytes':MAX_TOTAL,'network_requests':0,'mirror':MIRROR}));return 0
 if os.environ.get('GITHUB_ACTIONS')!='true' or os.environ.get('GITHUB_REPOSITORY')!='najeebhtamy3w-dev/makeup-house-ai-advisor' or os.environ.get('GITHUB_REF')!='refs/heads/work-v32-unified-scientific-core':raise ProbeError('AUTHORIZED_CI_ONLY_NO_LOCAL_DOWNLOAD')
 output=Path(args.output);output.mkdir(parents=True,exist_ok=True)
 if any(output.iterdir()):raise ProbeError('REFUSE_OVERWRITE_EXISTING_PROBE')
 trusted={}
 if args.trusted_checksums_json:
  if args.trusted_checksums_json.stat().st_size>65536:raise ProbeError('TRUSTED_PIN_FILE_TOO_LARGE')
  trusted=json.loads(args.trusted_checksums_json.read_text())
  if not isinstance(trusted,dict) or any(path not in PATHS or not isinstance(value,str) or not re.fullmatch('[0-9a-f]{64}',value) for path,value in trusted.items()):raise ProbeError('TRUSTED_PIN_SCHEMA')
 reader=Reader();results=[];failure=None
 try:results=run(reader,output,trusted)
 except Exception as error:failure={'type':type(error).__name__,'reason':str(error) if isinstance(error,ProbeError) else 'BOUNDED_MIRROR_PROBE_ERROR'}
 finally:
  report={'status':'MIRROR_POM_SAMPLE_REACHABLE_NOT_BUILD_ACCEPTANCE' if failure is None else 'BLOCKED_NO_BUILD_PASS','mirror':MIRROR,'primary_documentation':DOC,'mirror_service_limit':'Google-hosted/documented; mirror own page says not an officially supported Google product; synchronization may lag','failed_source_run':FAILED_RUN,'source_commit':os.environ.get('GITHUB_SHA'),'requests':reader.requests,'body_bytes':reader.bytes,'max_body_bytes':MAX_TOTAL,'results':reader.artifacts,'failure':failure,'request_records':reader.records,'central_origin_requests':0,'retry_performed':False,'dependency_versions_changed':False,'tls_verification_disabled':False,'gradle_build_executed':False,'apk_produced':False}
  (output/'result.json').write_text(json.dumps(report,indent=2)+'\n');print(json.dumps({'status':report['status'],'requests':reader.requests,'body_bytes':reader.bytes,'failure':failure}))
 return 0 if failure is None else 1

if __name__=='__main__':raise SystemExit(main())
