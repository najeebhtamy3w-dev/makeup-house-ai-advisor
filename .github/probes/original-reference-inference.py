#!/usr/bin/env python3
"""Bounded independent original BF16 CPU reference. Explicit request required; no GGUF calls."""
import argparse
from collections import Counter
import hashlib
import json
import os
from pathlib import Path
import re
import resource
import signal
import socket
import subprocess
import sys
import time
import urllib.request

ROOT=Path(__file__).resolve().parents[2]
REVISION='15852e8c16360a2fea060d615a32b45270f8a8fc'
TRANSFORMERS='349814829b7758e7e3955490754d9e18bf2d72f2'
METADATA_SHA='7f47702a823dc23a9de037c85b4bc90e106501fbc600393ed68ac68e7248ad2e'
SOURCE_ARCHIVE_SHA='7bee96c066e69260f3d6934acdeeca8e490bff7dcb702221692b2e45748941b4'
FROZEN_REQUESTS_SHA='63b3ed64690d73394e9a5cb75c75c148931a264e52cb9e21bc770096d2908604'
MAX_RSS=13*1024**3
MAX_NEW_TOKENS=2048
CALL_SECONDS=600
LOAD_SECONDS=240
OUTPUT=ROOT/'artifacts/original-reference-inference'
METADATA=Path(os.environ.get('ORIGINAL_REFERENCE_METADATA_DIR',str(ROOT/'docs/v3.2/v82/original-reference-metadata')))
CACHE=Path(os.environ.get('ORIGINAL_REFERENCE_MODEL_CACHE',str(Path.home()/'.cache/makeup-house-probes'/('qwen35-original-'+REVISION))))
RESPONSE_IDS=('v82-scoped-correction-nonthinking','v82-inci-fragrance-contrast-nonthinking')
OFFLINE_ENV={'HF_HUB_OFFLINE':'1','TRANSFORMERS_OFFLINE':'1','HF_DATASETS_OFFLINE':'1','HF_HUB_DISABLE_TELEMETRY':'1','USE_HUB_KERNELS':'0','OMP_NUM_THREADS':'2','MKL_NUM_THREADS':'2','OPENBLAS_NUM_THREADS':'2','TOKENIZERS_PARALLELISM':'false'}
TOKENIZER_ASSETS={'config.json','tokenizer_config.json','tokenizer.json','chat_template.jinja','model.safetensors.index.json','preprocessor_config.json'}


def sha(path):
 with path.open('rb') as f:return hashlib.file_digest(f,'sha256').hexdigest()
def save(name,data):
 OUTPUT.mkdir(parents=True,exist_ok=True);target=OUTPUT/name;temporary=target.with_name(target.name+'.tmp');temporary.write_text(json.dumps(data,ensure_ascii=False,indent=2)+'\n');os.replace(temporary,target)
def metadata():
 path=METADATA/'inventory-and-resource-assessment.json'
 if sha(path)!=METADATA_SHA:raise RuntimeError('REVIEWED_METADATA_REPORT_HASH_REQUIRED')
 data=json.loads(path.read_text())
 if data['original_revision']!=REVISION or data['transformers_commit']!=TRANSFORMERS or data['transformers_archive_sha256']!=SOURCE_ARCHIVE_SHA:raise RuntimeError('REVIEWED_SOURCE_IDENTITY_MISMATCH')
 return data

def authorize():
 if os.environ.get('GITHUB_ACTIONS')!='true' or os.environ.get('GITHUB_REPOSITORY')!='najeebhtamy3w-dev/makeup-house-ai-advisor' or os.environ.get('GITHUB_REF')!='refs/heads/work-v32-unified-scientific-core':raise RuntimeError('AUTHORIZED_REFERENCE_CI_ONLY')
 if os.environ.get('ORIGINAL_REFERENCE_EXECUTION_AUTHORIZED')!='after-metadata-review':raise RuntimeError('METADATA_RESOURCE_REVIEW_REQUIRED')
 if os.environ.get('GITHUB_EVENT_NAME')=='push':
  path=ROOT/'.github/original-reference-execution-request.json'
  request=json.loads(path.read_text())
  expected={'purpose':'original-reference-two-nonthinking-cases','original_revision':REVISION,'metadata_report_sha256':METADATA_SHA,'frozen_requests_sha256':FROZEN_REQUESTS_SHA,'cpu_dtype':'bfloat16','max_rss_bytes':MAX_RSS,'max_new_tokens':MAX_NEW_TOKENS,'allow_missing_original_weights_download':True}
  if request!=expected:raise RuntimeError('EXPLICIT_PUBLIC_REFERENCE_REQUEST_MISMATCH')
 elif os.environ.get('GITHUB_EVENT_NAME')!='workflow_dispatch':raise RuntimeError('EXPLICIT_REFERENCE_EVENT_REQUIRED')

def memory_check():
 data=metadata();config=json.loads((METADATA/'original-config.json').read_text())
 if config.get('text_config',{}).get('dtype')!='bfloat16':raise RuntimeError('ORIGINAL_BF16_DTYPE_REQUIRED_NO_F32_FALLBACK')
 # Conservative BF16 resident+loading-copy allowance plus2GiB runtime. F32 is
 # intentionally refused: prior metadata estimated15.79GB against16.76GB RAM.
 estimate=data['weight_file_bytes']*2+2*1024**3
 physical=os.sysconf('SC_PAGE_SIZE')*os.sysconf('SC_PHYS_PAGES')
 memory=Path('/proc/meminfo').read_text();match=re.search(r'^MemAvailable:\s+(\d+) kB$',memory,re.M)
 available=int(match[1])*1024 if match else 0
 safe=estimate<=MAX_RSS and available>=estimate+512*1024**2 and physical>=MAX_RSS+1024**3
 report={'status':'PASS_BF16_RESOURCE_BUDGET' if safe else 'BLOCKED_UNSAFE_REFERENCE_RAM','dtype':'bfloat16','weight_bytes':data['weight_file_bytes'],'estimated_peak_with_loading_copy_and_runtime':estimate,'rss_kill_limit':MAX_RSS,'physical_ram':physical,'available_ram':available,'f32_fallback_allowed':False,'no_model_weights_fetched_here':True,'estimate_not_fit_proof':True}
 save('resource-check.json',report)
 if not safe:raise RuntimeError('REFERENCE_MEMORY_ESTIMATE_UNSAFE_NO_WEIGHT_DOWNLOAD')
 return report

def require_report(name,status):
 data=json.loads((OUTPUT/name).read_text())
 if data.get('status')!=status:raise RuntimeError('REQUIRED_PRIOR_PHASE_NOT_PASSED_'+name)
 return data

def check_asset(path,item):
 if not path.is_file() or path.stat().st_size!=item['bytes']:return False
 if item['recorded_lfs_sha256']:return sha(path)==item['recorded_lfs_sha256']
 digest=hashlib.sha1(b'blob '+str(item['bytes']).encode()+b'\0')
 with path.open('rb') as f:
  for chunk in iter(lambda:f.read(1024**2),b''):digest.update(chunk)
 return digest.hexdigest()==item['git_blob']

def missing_asset(item):
 name=item['file']
 if '/' in name or not re.fullmatch(r'[A-Za-z0-9_.-]+',name):raise RuntimeError('UNSAFE_ASSET_NAME')
 target=CACHE/name
 if target.exists():
  if not check_asset(target,item):raise RuntimeError('INVALID_CACHED_ORIGINAL_ASSET_PRESERVED_'+name)
  return {'file':name,'reused':True,'downloaded_bytes':0,'sha256':sha(target)}
 partial=target.with_name(target.name+'.part');size=item['bytes'];started=time.monotonic();received=0
 offset=partial.stat().st_size if partial.exists() else 0
 if offset>size:raise RuntimeError('ORIGINAL_PARTIAL_OVERSIZED_PRESERVED')
 while offset<size:
  if time.monotonic()-started>900:raise RuntimeError('ORIGINAL_ASSET_TOTAL_DOWNLOAD_TIMEOUT')
  end=min(size-1,offset+64*1024**2-1)
  request=urllib.request.Request(f'https://huggingface.co/Qwen/Qwen3.5-2B/resolve/{REVISION}/{name}?download=true&mh_reference_offset={offset}',headers={'Range':f'bytes={offset}-{end}','Accept-Encoding':'identity'})
  with urllib.request.urlopen(request,timeout=90) as response:
   expected=end-offset+1
   if response.status==206:
    if response.headers.get('Content-Range')!=f'bytes {offset}-{end}/{size}':raise RuntimeError('ORIGINAL_RANGE_MISMATCH')
   elif response.status==200 and offset==0:
    expected=size
   else:raise RuntimeError('ORIGINAL_RANGE_IGNORED_BODY_NOT_READ')
   if response.headers.get('Content-Encoding','identity')!='identity' or response.headers.get('Content-Length')!=str(expected):raise RuntimeError('ORIGINAL_RESPONSE_LENGTH_OR_ENCODING')
   with partial.open('ab') as out:
    remaining=expected
    while remaining:
     if time.monotonic()-started>900:raise RuntimeError('ORIGINAL_ASSET_BODY_DEADLINE_PARTIAL_PRESERVED')
     chunk=response.read(min(1024**2,remaining))
     if not chunk:raise RuntimeError('ORIGINAL_SHORT_BODY_PARTIAL_PRESERVED')
     out.write(chunk);remaining-=len(chunk);offset+=len(chunk);received+=len(chunk)
 if not check_asset(partial,item):raise RuntimeError('ORIGINAL_ASSET_HASH_MISMATCH_PARTIAL_PRESERVED')
 os.replace(partial,target)
 return {'file':name,'reused':False,'downloaded_bytes':received,'sha256':sha(target)}

def prepare_assets(weights):
 memory_check();require_report('preflight.json','PASS_TINY_BF16_CPU_PATH')
 if weights:require_report('template-check.json','PASS_EXACT_ORIGINAL_TEMPLATE_BYTES')
 CACHE.mkdir(parents=True,exist_ok=True);records=[]
 for item in metadata()['assets']:
  is_weight=item['file'].endswith('.safetensors')
  if is_weight!=weights:continue
  if not weights and item['file'] not in TOKENIZER_ASSETS:continue
  # Reuse verified small files from the metadata artifact before network fetch.
  saved=METADATA/('original-'+item['file'].replace('/','_'))
  if not weights and not (CACHE/item['file']).exists() and check_asset(saved,item):
   (CACHE/item['file']).write_bytes(saved.read_bytes())
  records.append(missing_asset(item))
 save('weights-verification.json' if weights else 'tokenizer-assets.json',{'status':'PASS_ORIGINAL_ASSET_IDENTITY','revision':REVISION,'weight_phase':weights,'files':records,'new_weight_bytes':sum(r['downloaded_bytes'] for r in records) if weights else 0})

def frozen_cases():
 path=ROOT/'docs/v3.2/v82/dialogue-mode/requests.jsonl'
 if sha(path)!=FROZEN_REQUESTS_SHA:raise RuntimeError('FROZEN_BASELINE_REQUESTS_CHANGED')
 requests=[json.loads(line) for line in path.read_text().splitlines()]
 cases=json.loads((ROOT/'.github/probes/dialogue-mode-cases.json').read_text())
 baseline=[json.loads(line) for line in (ROOT/'docs/v3.2/v82/dialogue-mode/responses.jsonl').read_text().splitlines()]
 selected=[r for r in requests if r['id'] in RESPONSE_IDS]
 if len(selected)!=2 or any(r['thinking'] or r['n_predict']!=MAX_NEW_TOKENS or r['temperature']!=0 or r['repeat_penalty']!=1 for r in selected):raise RuntimeError('EXACT_TWO_GREEDY_BASELINE_REQUESTS_REQUIRED')
 return selected,cases,baseline

def deny_network():
 os.environ.update(OFFLINE_ENV)
 def denied(*args,**kwargs):raise RuntimeError('NETWORK_FORBIDDEN_DURING_REFERENCE_MODEL_EXECUTION')
 socket.create_connection=denied
 socket.socket.connect=denied


def runtime():
 # An OS-enforced address-space ceiling also bounds RSS; the watcher below
 # additionally records RSS. Virtual-reservation failure is an explicit blocker,
 # not evidence that a less restrictive resident-only policy could not fit.
 resource.setrlimit(resource.RLIMIT_AS,(MAX_RSS,MAX_RSS))
 resource.setrlimit(resource.RLIMIT_CORE,(0,0))
 deny_network()
 import torch,transformers
 if torch.__version__.split('+')[0]!='2.11.0' or transformers.__version__!='5.25.0.dev0':raise RuntimeError('PINNED_REFERENCE_DEPENDENCY_VERSION_REQUIRED')
 package=Path(transformers.__file__).parent
 pinned={'modeling_qwen3_5.py':'5b3266c1fd03301f1345edee1c42e218e51449d3','configuration_qwen3_5.py':'5bf4951a7d59e475dc68897ccba7fc2881491129'}
 for name,wanted in pinned.items():
  data=(package/'models/qwen3_5'/name).read_bytes()
  if hashlib.sha1(b'blob '+str(len(data)).encode()+b'\0'+data).hexdigest()!=wanted:raise RuntimeError('INSTALLED_ORIGINAL_REFERENCE_SOURCE_MISMATCH')
 torch.set_num_threads(2);torch.set_num_interop_threads(2);torch.manual_seed(42)
 return torch,transformers

def progress(phase,case_id=None):
 save('progress.json',{'phase':phase,'case_id':case_id,'started_monotonic':time.monotonic()})

def child_preflight():
 progress('tiny_preflight')
 torch,transformers=runtime()
 from transformers import Qwen3_5Config,Qwen3_5ForConditionalGeneration
 text={'vocab_size':128,'hidden_size':128,'intermediate_size':256,'num_hidden_layers':2,'num_attention_heads':2,'num_key_value_heads':1,'head_dim':64,'linear_num_key_heads':4,'linear_num_value_heads':4,'linear_key_head_dim':16,'linear_value_head_dim':16,'linear_conv_kernel_dim':4,'layer_types':['linear_attention','full_attention'],'max_position_embeddings':128,'tie_word_embeddings':True,'bos_token_id':1,'eos_token_id':2,'pad_token_id':0,'rope_parameters':{'rope_type':'default','rope_theta':1000000,'partial_rotary_factor':0.25,'mrope_section':[2,3,3],'mrope_interleaved':True}}
 vision={'depth':1,'hidden_size':64,'intermediate_size':128,'num_heads':4,'out_hidden_size':128,'num_position_embeddings':16,'patch_size':8,'temporal_patch_size':1,'spatial_merge_size':1}
 config=Qwen3_5Config(text_config=text,vision_config=vision,image_token_id=124,video_token_id=123,vision_start_token_id=125,vision_end_token_id=126)
 config._attn_implementation='eager';config.text_config._attn_implementation='eager';config.vision_config._attn_implementation='eager'
 model=Qwen3_5ForConditionalGeneration(config).to(device='cpu',dtype=torch.bfloat16).eval();model.set_use_kernels(False)
 ids=torch.tensor([[1,10,11,12]],device='cpu')
 with torch.inference_mode():
  first=model(input_ids=ids,attention_mask=torch.ones_like(ids),use_cache=True,return_dict=True)
  if not torch.isfinite(first.logits).all() or first.cache is None:raise RuntimeError('TINY_CPU_PREFILL_INVALID')
  second=model(input_ids=torch.tensor([[13]]),cache=first.cache,use_cache=True,return_dict=True)
  if not torch.isfinite(second.logits).all():raise RuntimeError('TINY_CPU_CACHED_DECODE_INVALID')
  generated=model.generate(input_ids=ids,attention_mask=torch.ones_like(ids),max_new_tokens=3,min_new_tokens=3,do_sample=False,use_cache=True,eos_token_id=2,pad_token_id=0)
 if generated.shape[-1]!=ids.shape[-1]+3 or model.use_kernels:raise RuntimeError('TINY_GENERATION_OR_KERNEL_POLICY')
 save('preflight.json',{'status':'PASS_TINY_BF16_CPU_PATH','scope':'Random tiny original-code configuration; no original weights and no semantic acceptance','dtype':'bfloat16','torch_version':torch.__version__,'transformers_version':transformers.__version__,'linear_attention':True,'full_attention':True,'cached_decode':True,'three_generation_steps':True,'external_hub_kernels':False,'network_allowed':False})

def template_check():
 deny_network()
 from transformers import AutoTokenizer
 selected,cases,baseline=frozen_cases();tokenizer=AutoTokenizer.from_pretrained(CACHE,local_files_only=True,trust_remote_code=False,use_fast=True)
 records=[]
 for request in selected:
  case=next(c for c in cases['cases'] if c['id']==request['case_id'])
  messages=[{'role':'system','content':cases['system']}]+case['messages']
  rendered=tokenizer.apply_chat_template(messages,tokenize=False,add_generation_prompt=True,enable_thinking=False)
  ids=tokenizer.encode(request['prompt'],add_special_tokens=False)
  same=rendered==request['prompt']
  records.append({'id':request['id'],'exact_prompt_bytes':same,'saved_prompt_sha256':hashlib.sha256(request['prompt'].encode()).hexdigest(),'original_template_prompt_sha256':hashlib.sha256(rendered.encode()).hexdigest(),'input_token_ids':ids,'input_tokens':len(ids),'native_token_id_equality':'NOT_COMPARED_NATIVE_IDS_NOT_IN_SAVED_ARTIFACT'})
 save('template-check.json',{'status':'PASS_EXACT_ORIGINAL_TEMPLATE_BYTES' if all(r['exact_prompt_bytes'] for r in records) else 'BLOCKED_ORIGINAL_TEMPLATE_DIFFERENCE','records':records,'original_revision':REVISION,'weights_downloaded_by_check':0})
 if not all(r['exact_prompt_bytes'] for r in records):raise RuntimeError('TEMPLATE_BYTE_MISMATCH_NO_WEIGHT_DOWNLOAD')

def child_infer():
 torch,transformers=runtime()
 require_report('preflight.json','PASS_TINY_BF16_CPU_PATH');require_report('template-check.json','PASS_EXACT_ORIGINAL_TEMPLATE_BYTES');require_report('weights-verification.json','PASS_ORIGINAL_ASSET_IDENTITY')
 selected,cases,baseline=frozen_cases()
 from transformers import AutoTokenizer,Qwen3_5ForConditionalGeneration
 from transformers.generation.streamers import BaseStreamer
 tokenizer=AutoTokenizer.from_pretrained(CACHE,local_files_only=True,trust_remote_code=False,use_fast=True)
 progress('model_load')
 model=Qwen3_5ForConditionalGeneration.from_pretrained(CACHE,dtype=torch.bfloat16,attn_implementation='eager',local_files_only=True,trust_remote_code=False,use_kernels=False).eval()
 if any(p.device.type!='cpu' for p in model.parameters()) or model.use_kernels:raise RuntimeError('CPU_ONLY_NO_HUB_KERNEL_POLICY')
 save('model-load.json',{'dtype_policy':'original BF16 with documented model-required F32 submodules allowed','parameter_dtype_counts':dict(Counter(str(p.dtype) for p in model.parameters())),'device':'cpu','use_kernels':model.use_kernels,'torch_version':torch.__version__,'transformers_version':transformers.__version__,'original_revision':REVISION,'transformers_commit':TRANSFORMERS})
 class Tokens(BaseStreamer):
  def __init__(self,path,prompt):self.path=path;self.initial=True;self.prompt=prompt
  def put(self,value):
   ids=value.detach().cpu().reshape(-1).tolist()
   if self.initial:
    if ids!=self.prompt:raise RuntimeError('STREAMER_PROMPT_IDS_MISMATCH')
    self.initial=False;return
   with self.path.open('a') as out:out.write(json.dumps({'token_ids':ids})+'\n');out.flush()
  def end(self):pass
 eos=model.config.text_config.eos_token_id
 for request in selected:
  encoded=tokenizer(request['prompt'],add_special_tokens=False,return_tensors='pt')
  expected=next(r for r in json.loads((OUTPUT/'template-check.json').read_text())['records'] if r['id']==request['id'])
  if encoded['input_ids'][0].tolist()!=expected['input_token_ids']:raise RuntimeError('INPUT_TOKEN_IDS_CHANGED_AFTER_TEMPLATE_CHECK')
  if encoded['input_ids'].shape[-1]+MAX_NEW_TOKENS>4096:raise RuntimeError('MATCHED_4096_CONTEXT_BUDGET_EXCEEDED')
  progress('generation',request['id']);started=time.monotonic()
  with torch.inference_mode():
   generated=model.generate(**encoded,max_new_tokens=MAX_NEW_TOKENS,do_sample=False,repetition_penalty=1.0,use_cache=True,eos_token_id=eos,pad_token_id=tokenizer.pad_token_id if tokenizer.pad_token_id is not None else eos,streamer=Tokens(OUTPUT/(request['id']+'-original-tokens.jsonl'),expected['input_token_ids']))
  tokens=generated[0,encoded['input_ids'].shape[-1]:].tolist();raw=tokenizer.decode(tokens,skip_special_tokens=False);final=tokenizer.decode(tokens,skip_special_tokens=True)
  eos_ids=[eos] if isinstance(eos,int) else eos
  complete=bool(tokens and tokens[-1] in eos_ids and len(tokens)<MAX_NEW_TOKENS)
  record={'id':request['id'],'backend':'original HF Transformers BF16 CPU','raw':raw,'final_text':final,'output_token_ids':tokens,'tokens':len(tokens),'elapsed_seconds':time.monotonic()-started,'finish_reason':'stop' if complete else 'length_or_missing_eos','execution':'STOPPED_REQUIRES_SEMANTIC_REVIEW' if complete else 'INCOMPLETE_NOT_ACCEPTED','semantic_acceptance':'NOT_ASSESSED','saved_GGUF_baseline':next(r for r in baseline if r['id']==request['id']),'sampling':{'do_sample':False,'max_new_tokens':MAX_NEW_TOKENS,'repetition_penalty':1.0,'top_k_top_p_temperature':'inactive under greedy; no stochastic change'},'native_generation_calls':0}
  with (OUTPUT/'responses.jsonl').open('a') as out:out.write(json.dumps(record,ensure_ascii=False)+'\n');out.flush()
 save('summary.json',{'status':'COMPLETED_TWO_ORIGINAL_CALLS_REVIEW_REQUIRED','original_generation_calls':2,'new_GGUF_generation_calls':0,'model_promoted':False,'production_changed':False,'android_acceptance':False,'source_revision_equivalence_to_GGUF_conversion':'UNKNOWN_DO_NOT_ATTRIBUTE_DIFFERENCE_TO_QUANTIZATION_ALONE'})

def supervised(phase):
 OUTPUT.mkdir(parents=True,exist_ok=True)
 marker=OUTPUT/('preflight.json' if phase=='preflight' else 'summary.json')
 if marker.exists():raise RuntimeError('REFUSE_REEXECUTE_COMPLETED_OR_PARTIAL_REFERENCE_PHASE')
 env=dict(os.environ,**OFFLINE_ENV)
 log=(OUTPUT/('preflight-runtime.log' if phase=='preflight' else 'original-runtime.log')).open('wb')
 command=[sys.executable,str(Path(__file__).resolve()),'child-'+phase]
 progress('initializing')
 process=subprocess.Popen(command,env=env,stdout=log,stderr=subprocess.STDOUT,start_new_session=True)
 peak=0;start=time.monotonic();failure=None
 try:
  while process.poll() is None:
   try:
    status=Path(f'/proc/{process.pid}/status').read_text();rss=int(re.search(r'^VmRSS:\s+(\d+) kB$',status,re.M)[1])*1024;peak=max(peak,rss)
   except (OSError,TypeError):pass
   if peak>MAX_RSS:failure='HARD_RSS_LIMIT';break
   elapsed=time.monotonic()-start
   budget=180 if phase=='preflight' else LOAD_SECONDS+2*CALL_SECONDS+120
   if elapsed>budget:failure='TOTAL_WALL_LIMIT';break
   progress_path=OUTPUT/'progress.json'
   if phase=='infer' and progress_path.exists():
    state=json.loads(progress_path.read_text())
    limit=CALL_SECONDS if state['phase']=='generation' else LOAD_SECONDS
    if time.monotonic()-state['started_monotonic']>limit:failure='CALL_OR_MODEL_LOAD_WALL_LIMIT';break
   time.sleep(.05)
  if failure:
   os.killpg(process.pid,signal.SIGKILL);process.wait(timeout=10)
  else:process.wait(timeout=10)
 finally:
  if process.poll() is None:os.killpg(process.pid,signal.SIGKILL);process.wait(timeout=10)
  log.close();save(phase+'-supervisor.json',{'child_exit':process.returncode,'failure':failure,'peak_observed_rss_bytes':peak,'rss_limit_bytes':MAX_RSS,'wall_seconds':time.monotonic()-start,'sampling_interval_seconds':.05,'os_address_space_limit_bytes':MAX_RSS,'address_space_limit_may_reject_virtual_reservations':True,'partial_generated_token_events_preserved':True})
 if failure or process.returncode:raise RuntimeError('REFERENCE_CHILD_FAILED_'+str(failure or process.returncode))


def main():
 parser=argparse.ArgumentParser(description=__doc__);parser.add_argument('phase',choices=['validate-only','resource-check','preflight','prepare-tokenizer','templates','prepare-weights','infer','child-preflight','child-infer']);args=parser.parse_args()
 if args.phase=='validate-only':
  selected,_,_=frozen_cases();print(json.dumps({'prepared_original_calls':len(selected),'new_GGUF_calls':0,'max_new_tokens':MAX_NEW_TOKENS,'rss_limit':MAX_RSS,'cpu_dtype':'bfloat16','no_network_or_inference_performed':True}));return
 authorize()
 if args.phase=='resource-check':memory_check()
 elif args.phase=='preflight':memory_check();supervised('preflight')
 elif args.phase=='prepare-tokenizer':prepare_assets(False)
 elif args.phase=='templates':template_check()
 elif args.phase=='prepare-weights':prepare_assets(True)
 elif args.phase=='infer':memory_check();supervised('infer')
 elif args.phase=='child-preflight':child_preflight()
 elif args.phase=='child-infer':child_infer()
if __name__=='__main__':
 try:main()
 except Exception as error:
  save('failure.json',{'status':'BLOCKED_OR_FAILED_NO_ACCEPTANCE','error_type':type(error).__name__,'reason':str(error) if isinstance(error,RuntimeError) else 'REFERENCE_EXECUTION_FAILED_SEE_PHASE_LOG','original_generation_acceptance':False,'model_promoted':False});raise
