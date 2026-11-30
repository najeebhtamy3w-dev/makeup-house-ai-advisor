#!/usr/bin/env python3
"""V8.2 isolated E5 conversion/parity proof. Never changes production model registry."""
import argparse,hashlib,json,os,pathlib,re,shutil,subprocess,sys,tarfile,time,urllib.request
ROOT=pathlib.Path(__file__).resolve().parents[2]
PIN='b1b770d90d94cad9e9ea5b993bdbc383a522fb28'
ARCHIVE_SHA='ae8556670b17c25931cd39eb7c95617650eaf6091bbcff206750583ddde1acb4'
META=json.loads((ROOT/'docs/v3.2/v68-semantic/intfloat__multilingual-e5-small.json').read_text())
CACHE=pathlib.Path(os.environ.get('MH_E5_CACHE',str(pathlib.Path.home()/'.cache/makeup-house-probes'/('e5-original-'+META['sha']))))
OUT=ROOT/'artifacts/e5-recovery'
FILES=['model.safetensors','config.json','tokenizer.json','tokenizer_config.json','special_tokens_map.json','sentencepiece.bpe.model']

def digest(path):
 with path.open('rb') as f:return hashlib.file_digest(f,'sha256').hexdigest()
def save(name,data):
 OUT.mkdir(parents=True,exist_ok=True);(OUT/name).write_text(json.dumps(data,ensure_ascii=False,indent=2)+'\n')
def run(args,name,timeout=900,env=None):
 OUT.mkdir(parents=True,exist_ok=True)
 with (OUT/name).open('wb') as log:subprocess.run([str(x) for x in args],stdout=log,stderr=subprocess.STDOUT,check=True,timeout=timeout,env=env)
def verify(path,item):
 if not path.is_file() or path.stat().st_size!=item['size']:return False
 if 'lfs' in item:return digest(path)==item['lfs']['sha256']
 data=path.read_bytes();return hashlib.sha1(b'blob '+str(len(data)).encode()+b'\0'+data).hexdigest()==item['blobId']
def download(url,path,size):
 """Resume bounded chunks, fail closed on ignored ranges, no unchecked assets."""
 part=path.with_name(path.name+'.part');offset=part.stat().st_size if part.exists() else 0
 if offset>size:raise RuntimeError('OVERSIZED_PARTIAL_PRESERVE_FOR_REVIEW')
 while offset<size:
  end=min(size-1,offset+32*1024*1024-1)
  request=urllib.request.Request(url+'?download=true&mh_e5_offset='+str(offset),headers={'Range':f'bytes={offset}-{end}','Accept-Encoding':'identity'})
  with urllib.request.urlopen(request,timeout=90) as response:
   status=response.status;limit=end-offset+1
   if status==206:
    if response.headers.get('Content-Range')!=f'bytes {offset}-{end}/{size}':raise RuntimeError('CONTENT_RANGE_MISMATCH')
   elif status==200 and offset==0 and size<=1024*1024:limit=size
   else:raise RuntimeError('RANGE_IGNORED_BODY_NOT_READ')
   if response.headers.get('Content-Encoding','identity')!='identity':raise RuntimeError('ENCODED_DOWNLOAD')
   if response.headers.get('Content-Length')!=str(limit):raise RuntimeError('LENGTH_MISMATCH')
   remaining=limit
   with part.open('ab') as target:
    while remaining:
     chunk=response.read(min(1024*1024,remaining))
     if not chunk:raise RuntimeError('SHORT_BODY')
     target.write(chunk);remaining-=len(chunk);offset+=len(chunk)
 os.replace(part,path)
def prepare():
 if os.environ.get('GITHUB_ACTIONS')!='true' or os.environ.get('GITHUB_REPOSITORY')!='najeebhtamy3w-dev/makeup-house-ai-advisor':raise RuntimeError('CI_ONLY_RECOVERY')
 CACHE.mkdir(parents=True,exist_ok=True);model=CACHE/'original';model.mkdir(exist_ok=True)
 records=[]
 for name in FILES:
  item=next(x for x in META['siblings'] if x['rfilename']==name);path=model/name;reused=verify(path,item)
  if path.exists() and not reused:raise RuntimeError('INVALID_CACHE_PRESERVED_'+name)
  if not reused:download(f'https://huggingface.co/{META["id"]}/resolve/{META["sha"]}/{name}',path,item['size'])
  if not verify(path,item):raise RuntimeError('ASSET_HASH_MISMATCH_'+name)
  records.append({'file':name,'bytes':item['size'],'sha256':digest(path),'cache_reused':reused})
 save('assets.json',{'revision':META['sha'],'files':records,'production_registry_changed':False})
 # Restore/build source only when absent. The complete original model is cached independently.
 source=CACHE/'llama';archive=CACHE/'llama.tar.gz'
 source_reused=source.is_dir()
 if not source.is_dir():
  if not archive.is_file():
   with urllib.request.urlopen(f'https://codeload.github.com/ggml-org/llama.cpp/tar.gz/{PIN}',timeout=90) as response,archive.with_suffix('.part').open('wb') as target:
    shutil.copyfileobj(response,target,1024*1024)
   os.replace(archive.with_suffix('.part'),archive)
  if digest(archive)!=ARCHIVE_SHA:raise RuntimeError('LLAMA_ARCHIVE_SHA')
  staging=CACHE/'llama-unpack';staging.mkdir(exist_ok=True)
  with tarfile.open(archive) as tar:tar.extractall(staging,filter='data')
  os.replace(staging/('llama.cpp-'+PIN),source)
 if not archive.is_file() or digest(archive)!=ARCHIVE_SHA:raise RuntimeError('SOURCE_ARCHIVE_IDENTITY_MISSING')
 save('recovery.json',{'source_pin':PIN,'source_archive_sha256':ARCHIVE_SHA,'source_reused':source_reused,'model_recovery':'verified before conversion'})

def convert():
 # XLM-R tokenizer is independent of BERT absolute position generation. Never
 # reclassify the encoder as XLMRobertaModel, which removes1+pad_token_id rows.
 source=CACHE/'llama';model=CACHE/'original';out=CACHE/'corrected-f16.gguf'
 config=json.loads((model/'config.json').read_text())
 if config!=json.loads((ROOT/'docs/v3.2/v68-semantic/ORIGINAL_CONFIG.json').read_text()):raise RuntimeError('CONFIG_IDENTITY')
 bert=source/'conversion/bert.py';data=bert.read_bytes()
 if hashlib.sha1(b'blob '+str(len(data)).encode()+b'\0'+data).hexdigest()!='150b2667cc6629c4cd107ca059a55eacfdef1026':raise RuntimeError('CONVERTER_IDENTITY')
 existing=CACHE/'conversion.json'
 if out.exists():
  if not existing.exists() or json.loads(existing.read_text()).get('sha256')!=digest(out):raise RuntimeError('UNVERIFIED_OUTPUT_PRESERVED')
  save('conversion.json',json.loads(existing.read_text()));return
 sys.path[:0]=[str(source),str(source/'gguf-py')]
 from conversion.bert import BertModel
 # Only tokenizer dispatch is changed. BertModel.__init__, hparams, position
 # tensor values and model architecture remain the original BERT implementation.
 BertModel.set_vocab=BertModel._xlmroberta_set_vocab
 import runpy
 sys.argv=[str(source/'convert_hf_to_gguf.py'),str(model),'--outfile',str(out),'--outtype','f16']
 runpy.run_path(str(source/'convert_hf_to_gguf.py'),run_name='__main__')
 report={'sha256':digest(out),'bytes':out.stat().st_size,'encoder_architecture':'BertModel','position_rows':512,'tokenizer_dispatch':'_xlmroberta_set_vocab_only','source_pin':PIN,'scientific_acceptance':False}
 existing.write_text(json.dumps(report,indent=2)+'\n');save('conversion.json',report)

def build():
 source=CACHE/'llama';cmake=CACHE/'embedding-project';cmake.mkdir(exist_ok=True)
 identity={'source_pin':PIN,'native_embedding_cpp_sha256':digest(ROOT/'native/embedding.cpp'),'host_source_sha256':digest(ROOT/'scripts/v68-semantic-host.cpp'),'portable_cpu':True}
 previous=CACHE/'runtime-identity.json';binary=CACHE/'build/e5-host'
 if previous.exists() and binary.exists():
  recorded=json.loads(previous.read_text())
  if recorded.get('identity')==identity and recorded.get('binary_sha256')==digest(binary):
   save('runtime.json',{**recorded,'cache_reused':True});return
 (cmake/'CMakeLists.txt').write_text('cmake_minimum_required(VERSION 3.22)\nproject(e5 LANGUAGES C CXX)\nset(CMAKE_CXX_STANDARD 17)\nset(BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)\n'+''.join(f'set({x} OFF CACHE BOOL "" FORCE)\n' for x in ['GGML_NATIVE','GGML_OPENMP','LLAMA_BUILD_TESTS','LLAMA_BUILD_EXAMPLES','LLAMA_BUILD_TOOLS','LLAMA_BUILD_SERVER','LLAMA_BUILD_APP','LLAMA_OPENSSL','LLAMA_BUILD_COMMON'])+f'add_subdirectory("{source}" llama-build)\nadd_executable(e5-host "{ROOT}/native/embedding.cpp" "{ROOT}/scripts/v68-semantic-host.cpp")\ntarget_include_directories(e5-host PRIVATE "{source}/vendor")\ntarget_link_libraries(e5-host PRIVATE llama)\n')
 run(['cmake','-S',cmake,'-B',CACHE/'build','-DCMAKE_BUILD_TYPE=Release'],'configure.log',120)
 run(['cmake','--build',CACHE/'build','--target','e5-host','-j2'],'build.log',900)
 record={'binary_sha256':digest(binary),'identity':identity,'cache_reused':False}
 previous.write_text(json.dumps(record,indent=2)+'\n');save('runtime.json',record)

def evaluate():
 import numpy as np
 import torch
 from transformers import AutoModel,AutoTokenizer
 sys.path.insert(0,str(CACHE/'llama/gguf-py'));import gguf
 torch.set_num_threads(2)
 modeldir=CACHE/'original';tokenizer=AutoTokenizer.from_pretrained(modeldir,local_files_only=True)
 model=AutoModel.from_pretrained(modeldir,local_files_only=True,trust_remote_code=False).eval()
 reader=gguf.GGUFReader(str(CACHE/'corrected-f16.gguf'))
 tensor=next(t for t in reader.tensors if t.name=='position_embd.weight')
 original=model.embeddings.position_embeddings.weight.detach().numpy()
 position_equal=np.array_equal(tensor.data,original)
 if not position_equal or tensor.data.shape!=(512,384):raise RuntimeError('CORRECTED_POSITION_PARITY')
 cases=json.loads((ROOT/'.github/probes/e5-recovery-cases.json').read_text())
 alltexts=[('passage: '+d['text']) for d in cases['documents']]+[('query: '+q['text']) for q in cases['queries']]
 references=[];tokens=[]
 with torch.inference_mode():
  for text in alltexts:
   batch=tokenizer([text],return_tensors='pt',padding=True,truncation=False)
   if batch['input_ids'].shape[1]>256:raise RuntimeError('FIXTURE_OVER_CONTEXT')
   output=model(**batch).last_hidden_state;mask=batch['attention_mask'].unsqueeze(-1)
   embedding=(output*mask).sum(1)/mask.sum(1)
   references.append(torch.nn.functional.normalize(embedding,p=2,dim=1)[0].numpy().tolist());tokens.append(batch['input_ids'][0].tolist())
 # Freeze reference tokens/vectors before native candidate inference. Never tune
 # cases or thresholds after observing candidate results.
 save('reference.json',{'texts':alltexts,'token_ids':tokens,'vectors':references,'backend':'original Transformers BertModel CPU F32 masked mean/L2'})
 requests=[{'texts':[d['text'] for d in cases['documents']],'query':False},{'texts':[q['text'] for q in cases['queries']],'query':True}]
 native=subprocess.run([str(CACHE/'build/e5-host'),str(CACHE/'corrected-f16.gguf')],input=''.join(json.dumps(x,ensure_ascii=False)+'\n' for x in requests),text=True,stdout=subprocess.PIPE,stderr=subprocess.PIPE,timeout=180)
 (OUT/'native-stderr.log').write_text(native.stderr);(OUT/'native-stdout.jsonl').write_text(native.stdout)
 if native.returncode!=0:raise RuntimeError('NATIVE_INFERENCE_FAILED')
 responses=[json.loads(x) for x in native.stdout.splitlines()]
 if len(responses)!=2 or any('vectors' not in x for x in responses):raise RuntimeError('NATIVE_VECTOR_PROTOCOL')
 vectors=np.asarray(responses[0]['vectors']+responses[1]['vectors']);ref=np.asarray(references)
 if vectors.shape!=ref.shape or vectors.shape[1]!=384 or not np.isfinite(vectors).all():raise RuntimeError('VECTOR_SHAPE_OR_FINITE')
 cosine=np.sum(vectors*ref,axis=1)/(np.linalg.norm(vectors,axis=1)*np.linalg.norm(ref,axis=1))
 norms=np.linalg.norm(vectors,axis=1)
 parity=bool(cosine.min()>=0.999 and np.max(np.abs(vectors-ref))<=0.01 and np.max(np.abs(norms-1))<=1e-5)
 n=len(cases['documents']);ranks=[]
 for i,query in enumerate(cases['queries']):
  scores=vectors[:n]@vectors[n+i];reference_scores=ref[:n]@ref[n+i]
  ranking=np.argsort(-scores).tolist();reference_ranking=np.argsort(-reference_scores).tolist()
  ranks.append({'id':query['id'],'language':query['language'],'expected':query['expected'],'top1':cases['documents'][ranking[0]]['id'],'reference_top1':cases['documents'][reference_ranking[0]]['id'],'hit1':cases['documents'][ranking[0]]['id']==query['expected'],'ranking':[{'id':cases['documents'][j]['id'],'score':float(scores[j])} for j in ranking]})
 report={'status':'PASS_HOST_PARITY_AND_RETRIEVAL' if parity and all(x['hit1'] for x in ranks) else 'FAIL_NO_PROMOTION','source_commit':os.environ.get('GITHUB_SHA'),'position_tensor_exact':position_equal,'min_reference_cosine':float(cosine.min()),'max_absolute_error':float(np.max(np.abs(vectors-ref))),'max_norm_error':float(np.max(np.abs(norms-1))),'reference_parity_pass':parity,'thresholds_frozen':{'min_cosine':0.999,'max_absolute_error':0.01,'max_norm_error':1e-5},'ranks':ranks,'hits':sum(x['hit1'] for x in ranks),'queries':len(ranks),'android_acceptance':False,'scientific_rag_integrated':False,'conversational_gate_pass':False,'production_model_promoted':False}
 save('result.json',report);print(json.dumps(report,ensure_ascii=False,indent=2))
 if not parity:raise RuntimeError('REFERENCE_EMBEDDING_PARITY_FAILED')
 if not all(row['hit1'] for row in ranks):raise RuntimeError('SEMANTIC_RETRIEVAL_ACCEPTANCE_FAILED')

def main():
 parser=argparse.ArgumentParser();parser.add_argument('phase',choices=['prepare','convert','build','evaluate']);args=parser.parse_args()
 try:globals()[args.phase]()
 except Exception as error:
  save('failure-'+args.phase+'.json',{'phase':args.phase,'error_type':type(error).__name__,'reason':str(error)[:500],'scientific_acceptance':False});raise
if __name__=='__main__':main()
