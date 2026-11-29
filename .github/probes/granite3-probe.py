"""One bounded real Host candidate, four raw calls. No model promotion or Android claims."""
import hashlib,json,os,pathlib,platform,re,shutil,subprocess,sys,tarfile,threading,time,urllib.error,urllib.request
if os.environ.get('GITHUB_ACTIONS')!='true' or os.environ.get('GITHUB_REPOSITORY')!='najeebhtamy3w-dev/makeup-house-ai-advisor' or os.environ.get('GITHUB_REF')!='refs/heads/work-v32-unified-scientific-core':
    raise SystemExit('This weight download/probe is restricted to the explicitly authorised engineering GitHub Actions branch')
ROOT=pathlib.Path(__file__).resolve().parents[2]
OUT=ROOT/'artifacts/granite3-host';OUT.mkdir(parents=True,exist_ok=True)
TEMP=pathlib.Path(os.environ['RUNNER_TEMP'])/'makeuphouse-granite3-probe';TEMP.mkdir(exist_ok=True)
DEADLINE=time.monotonic()+22*60
PIN='b1b770d90d94cad9e9ea5b993bdbc383a522fb28'
SOURCE_SHA='ae8556670b17c25931cd39eb7c95617650eaf6091bbcff206750583ddde1acb4'
manifest=json.loads((ROOT/'.github/probes/granite3-manifest.json').read_text())
CACHE=pathlib.Path.home()/'.cache/makeup-house-probes'/('granite3-'+manifest['sha256']);CACHE.mkdir(parents=True,exist_ok=True)
case_file=json.loads((ROOT/'.github/probes/gemma3-cases.json').read_text())
assert len(case_file['cases'])==4
BASE='http://127.0.0.1:18081';server=None;server_log=None;stop=threading.Event();ram=[];results=[]
local=urllib.request.build_opener(urllib.request.ProxyHandler({}))
def save(name,data): (OUT/name).write_text(json.dumps(data,ensure_ascii=False,indent=2)+'\n')
def remaining(cap):
    value=min(cap,DEADLINE-time.monotonic())
    if value<=0:raise TimeoutError('PROBE_TOTAL_DEADLINE')
    return value
protocol={'source_commit':os.environ.get('GITHUB_SHA'),'platform':platform.platform(),'architecture':platform.machine(),'cpu_threads':2,'system_memory_bytes':os.sysconf('SC_PAGE_SIZE')*os.sysconf('SC_PHYS_PAGES'),'llama_commit':PIN,'llama_archive_sha256':SOURCE_SHA,'candidate':manifest,'sampling':{'temperature':0,'seed':42,'max_tokens':256,'cache_prompt':False},'context':4096,'parallel':1,'max_actual_inference_calls':4,'template':'Exact official embedded Granite GGUF Jinja, thinking=false via supported kwargs; no custom prefix','scope':'Raw text Host native CPU; not app planner/agents, Android/JNI/Samsung, VLM or acceptance holdout','comparison_limits':'First2questions reuse preserved2Bdevelopment inputs; embeddedtemplate/server/API/host differ, so not an exact causal quality/performance comparison. Twootherquestions are new development probes. No numerical PASS or model promotion.','model_weights_download':'One NEW candidate in CI only. Exact-SHA verified public-model cache may be reused; no baseline redownload or weight artifact/Git upload. Cache includes model terms and notice, never signing keys/user data.','cases':case_file['cases']}
save('protocol.json',protocol)
(OUT/'requests.jsonl').write_text('')
for case in case_file['cases']:
    request={'model':'granite3.3-2b-instruct-host-candidate','messages':[{'role':'system','content':case_file['system']}]+case['messages'],'temperature':0,'seed':42,'max_tokens':256,'stream':True,'stream_options':{'include_usage':True},'cache_prompt':False,'timings_per_token':True,'chat_template_kwargs':{'thinking':False}}
    case['request']=request
    with (OUT/'requests.jsonl').open('a') as f:f.write(json.dumps({'id':case['id'],'request':request},ensure_ascii=False)+'\n')
def model_download():
    for license_file in ['granite3-LICENSE.txt','granite3-NOTICE.txt']:
        if not (ROOT/'.github/probes'/license_file).is_file():raise RuntimeError('GRANITE_TERMS_SNAPSHOT_MISSING')
    target=CACHE/manifest['file_name'];partial=CACHE/(manifest['file_name']+'.part');offset=partial.stat().st_size if partial.exists() else 0
    if target.exists():
        with target.open('rb') as f:
            if target.stat().st_size!=manifest['size'] or f.read(4)!=b'GGUF':raise RuntimeError('CACHED_MODEL_IDENTITY_INVALID')
            f.seek(0);digest=hashlib.file_digest(f,'sha256').hexdigest()
        if digest!=manifest['sha256']:raise RuntimeError('CACHED_MODEL_SHA256_INVALID')
        save('model-verification.json',{'size':target.stat().st_size,'sha256':digest,'gguf_magic':True,'revision':manifest['revision'],'cache_reused':True,'weight_download_bytes':0})
        return target
    # Immutable revision plus final exact SHA. Bounded partial HTTP responses are continued, never treated as complete.
    started=time.monotonic();segments=[]
    while offset<manifest['size']:
        if time.monotonic()-started>360:raise TimeoutError('MODEL_DOWNLOAD_DEADLINE')
        end=min(offset+64*1024*1024-1,manifest['size']-1)
        request=urllib.request.Request(manifest['url']+'?download=true&mh_offset='+str(offset),headers={'Range':f'bytes={offset}-{end}'})
        with urllib.request.urlopen(request,timeout=remaining(60)) as r:
            status=r.status;header=r.headers.get('Content-Range');part_limit=manifest['size']-offset
            if status==206:
                m=re.fullmatch(r'bytes (\d+)-(\d+)/(\d+)',header or '')
                if not m or int(m[1])!=offset or int(m[3])!=manifest['size'] or int(m[2])<offset:raise RuntimeError('MODEL_CONTENT_RANGE_MISMATCH')
                part_limit=int(m[2])-offset+1
            elif status!=200 or offset!=0:raise RuntimeError('MODEL_RANGE_IGNORED_OR_BAD_STATUS')
            count=0
            with partial.open('ab' if offset else 'wb') as f:
                while True:
                    chunk=r.read(1024*1024)
                    if not chunk:break
                    count+=len(chunk)
                    if count>part_limit:raise RuntimeError('MODEL_RESPONSE_OVERSIZE')
                    f.write(chunk);remaining(60)
            if count<1 or count!=part_limit:raise RuntimeError('MODEL_INCOMPLETE_SEGMENT')
            segments.append({'offset':offset,'status':status,'content_range':header,'bytes':count});offset+=count
            save('download-state.json',{'bytes':offset,'segments':segments})
    if partial.stat().st_size!=manifest['size']:raise RuntimeError('MODEL_SIZE_MISMATCH')
    with partial.open('rb') as f:
        if f.read(4)!=b'GGUF':raise RuntimeError('MODEL_NOT_GGUF')
        f.seek(0);digest=hashlib.file_digest(f,'sha256').hexdigest()
    if digest!=manifest['sha256']:raise RuntimeError('MODEL_SHA256_MISMATCH')
    partial.rename(target)
    (CACHE/'MANIFEST.json').write_text(json.dumps(manifest,indent=2)+'\n')
    (CACHE/'NOTICE.txt').write_text('Apache-2.0; upstream IBM Granite. Official GGUF: '+manifest['repository']+' revision '+manifest['revision']+'.\nIsolated Host evaluation, no model adoption.\n')
    for name in ['granite3-LICENSE.txt','granite3-NOTICE.txt']:
        document=ROOT/'.github/probes'/name
        if document.is_file():shutil.copy2(document,CACHE/name)
    save('model-verification.json',{'size':target.stat().st_size,'sha256':digest,'gguf_magic':True,'revision':manifest['revision'],'download_elapsed_ms':round((time.monotonic()-started)*1000)})
    return target

def run(command,log,timeout=600):
    with (OUT/log).open('w') as f:subprocess.run(command,cwd=ROOT,stdout=f,stderr=subprocess.STDOUT,timeout=remaining(timeout),check=True)

def http(path,payload=None,timeout=15):
    req=urllib.request.Request(BASE+path,data=None if payload is None else json.dumps(payload).encode(),headers={'Content-Type':'application/json'})
    with local.open(req,timeout=remaining(timeout)) as r:return json.load(r)

def memory_watch():
    while not stop.wait(.25):
        try:
            status=pathlib.Path(f'/proc/{server.pid}/status').read_text()
            row={'monotonic_s':time.monotonic(),'vm_hwm_kb':int(re.search(r'^VmHWM:\s+(\d+)',status,re.M)[1]),'vm_rss_kb':int(re.search(r'^VmRSS:\s+(\d+)',status,re.M)[1])}
            ram.append(row)
        except (FileNotFoundError,TypeError):pass

failure=None
try:
    runtime=pathlib.Path(os.environ['GRANITE_RUNTIME_CACHE'])
    runtime_identity={'llama_commit':PIN,'source_sha256':SOURCE_SHA,'cpu_key':os.environ['GRANITE_CPU_KEY'],'flags':'release-native-cpu-no-gpu-no-ui-openssl-off-connect-off-v1'}
    binary=runtime/'bin/llama-server'
    if binary.is_file() and (runtime/'identity.json').is_file() and json.loads((runtime/'identity.json').read_text())==runtime_identity:
        cached_hashes=json.loads((runtime/'checksums.json').read_text())
        for name,digest in cached_hashes.items():
            with (runtime/name).open('rb') as handle:assert hashlib.file_digest(handle,'sha256').hexdigest()==digest,'RUNTIME_CACHE_SHA256_INVALID'
        save('runtime-cache.json',{'reused':True,'identity':runtime_identity})
    else:
        archive=TEMP/'llama.tar.gz'
        with urllib.request.urlopen(f'https://codeload.github.com/ggml-org/llama.cpp/tar.gz/{PIN}',timeout=remaining(60)) as source,archive.open('wb') as dest:shutil.copyfileobj(source,dest,1024*1024)
        with archive.open('rb') as f:assert hashlib.file_digest(f,'sha256').hexdigest()==SOURCE_SHA,'LLAMA_ARCHIVE_SHA256'
        src=TEMP/'llama';src.mkdir(exist_ok=True)
        with tarfile.open(archive) as tar:tar.extractall(src,filter='data')
        source=next(src.glob('llama.cpp-*'));build=TEMP/'build'
        assert '"granite"' in (source/'src/llama-arch.cpp').read_text(),'GRANITE_ARCH_MISSING'
        cmake=['cmake','-S',str(source),'-B',str(build),'-DCMAKE_BUILD_TYPE=Release','-DGGML_NATIVE=ON','-DGGML_CUDA=OFF','-DGGML_VULKAN=OFF','-DLLAMA_BUILD_TESTS=OFF','-DLLAMA_BUILD_EXAMPLES=OFF','-DLLAMA_BUILD_APP=OFF','-DLLAMA_BUILD_TOOLS=ON','-DLLAMA_BUILD_SERVER=ON','-DLLAMA_BUILD_UI=OFF','-DLLAMA_USE_PREBUILT_UI=OFF','-DLLAMA_OPENSSL=OFF','-DLLAMA_CONNECT=OFF']
        save('build-commands.json',[cmake,['cmake','--build',str(build),'--target','llama-server','--parallel','2']])
        run(cmake,'cmake-configure.log',120);run(['cmake','--build',str(build),'--target','llama-server','--parallel','2'],'cmake-build.log',600)
        runtime.mkdir(parents=True,exist_ok=True)
        shutil.copytree(build/'bin',runtime/'bin',dirs_exist_ok=True)
        shutil.copy2(source/'LICENSE',runtime/'LICENSE')
        (runtime/'identity.json').write_text(json.dumps(runtime_identity,indent=2)+'\n')
        (runtime/'checksums.json').write_text(json.dumps({str(f.relative_to(runtime)):hashlib.file_digest(f.open('rb'),'sha256').hexdigest() for f in runtime.rglob('*') if f.is_file() and f.name!='checksums.json'},indent=2)+'\n')
        save('runtime-cache.json',{'reused':False,'identity':runtime_identity})
    # Force copied dependencies: restored binaries cannot rely on a previous runner's build path.
    os.environ['LD_LIBRARY_PATH']=str(runtime/'bin')+(':'+os.environ['LD_LIBRARY_PATH'] if os.environ.get('LD_LIBRARY_PATH') else '')
    save('server-binary.json',{'sha256':hashlib.file_digest(binary.open('rb'),'sha256').hexdigest(),'runtime_identity':runtime_identity})
    run([str(binary),'--version'],'server-version.log',20)
    run([str(binary),'--help'],'server-help.log',20)
    save('runtime-verification.json',{'identity':runtime_identity,'files':{str(f.relative_to(runtime)):hashlib.file_digest(f.open('rb'),'sha256').hexdigest() for f in runtime.rglob('*') if f.is_file()}})
    model=model_download()
    command=[str(binary),'-m',str(model),'--host','127.0.0.1','--port','18081','--ctx-size','4096','--parallel','1','--threads','2','--threads-batch','2','--n-gpu-layers','0','--jinja','--no-webui','--chat-template-kwargs','{"thinking":false}']
    save('server-command.json',command);server_log=(OUT/'server.log').open('w');started=time.monotonic();server=subprocess.Popen(command,stdout=server_log,stderr=subprocess.STDOUT,cwd=ROOT)
    watcher=threading.Thread(target=memory_watch,daemon=True);watcher.start()
    while True:
        if server.poll() is not None:raise RuntimeError('SERVER_EXITED_BEFORE_READY')
        if time.monotonic()-started>120:raise TimeoutError('SERVER_READY_DEADLINE')
        try:
            if http('/health',timeout=2).get('status')=='ok':break
        except (urllib.error.URLError,TimeoutError,ConnectionError):pass
        time.sleep(.5)
    save('server-ready.json',{'elapsed_ms':round((time.monotonic()-started)*1000),'meaning':'Server ready elapsed time; not a pure model load timer'})
    props=http('/props');save('server-props.json',props)
    template=props.get('chat_template','')
    expected=json.loads((ROOT/'.github/probes/granite3-official-metadata.json').read_text())['gguf']['chat_template']
    if template!=expected or 'elif thinking' not in template:raise RuntimeError('EXPECTED_EMBEDDED_GRANITE_TEMPLATE_NOT_CONFIRMED')
    save('template-identity.json',{'sha256':hashlib.sha256(template.encode()).hexdigest(),'template':template})
    # Render all prompts before inference; endpoint applies actual embedded Jinja but generates no tokens.
    rendered=[]
    for case in case_file['cases']:rendered.append({'id':case['id'],'rendered':http('/apply-template',{'messages':case['request']['messages'],'chat_template_kwargs':{'thinking':False}})})
    save('rendered-prompts.json',rendered)
    for row in rendered:
        prompt=row['rendered'].get('prompt','')
        if not prompt.endswith('<|start_of_role|>assistant<|end_of_role|>') or '<think>' in prompt or 'Respond to every user query' in prompt:raise RuntimeError('NONTHINKING_NATIVE_PROMPT_NOT_CONFIRMED')
    save('thinking-verification.json',{'thinking':False,'cli_default':False,'request_kwargs':False,'embedded_template_exact_match':True,'all_four_native_assistant_prefixes_confirmed':True,'custom_wrapper':False})
    for case in case_file['cases']:
        request=case['request'];started=time.monotonic();first=None;parts=[];finish=None;usage=None;timings=None;chunks=[]
        req=urllib.request.Request(BASE+'/v1/chat/completions',data=json.dumps(request,ensure_ascii=False).encode(),headers={'Content-Type':'application/json'})
        with local.open(req,timeout=remaining(180)) as response,(OUT/(case['id']+'.sse')).open('w') as raw:
            while True:
                remaining(180)
                if time.monotonic()-started>180:raise TimeoutError('INFERENCE_REQUEST_DEADLINE')
                line=response.readline()
                if not line:break
                text=line.decode('utf8');raw.write(text);raw.flush()
                if not text.startswith('data:'):continue
                value=text[5:].strip()
                if value=='[DONE]':break
                chunk=json.loads(value);chunks.append(chunk)
                if chunk.get('usage'):usage=chunk['usage']
                if chunk.get('timings'):timings=chunk['timings']
                for choice in chunk.get('choices',[]):
                    content=choice.get('delta',{}).get('content')
                    if content:
                        if first is None:first=time.monotonic()
                        parts.append(content)
                    if choice.get('finish_reason') is not None:finish=choice['finish_reason']
        result={'id':case['id'],'text':''.join(parts),'finish_reason':finish,'usage':usage,'timings':timings,'ttft_ms':None if first is None else round((first-started)*1000),'request_elapsed_ms':round((time.monotonic()-started)*1000),'chunks':chunks,'semantic_acceptance':'NOT_ASSESSED','platform':'HOST_CPU_NOT_ANDROID'}
        results.append(result)
        with (OUT/'responses.jsonl').open('a') as f:f.write(json.dumps(result,ensure_ascii=False)+'\n')
        if not parts or finish is None:raise RuntimeError('EMPTY_OR_INCOMPLETE_SERVER_RESPONSE')
except Exception as error:
    failure={'type':type(error).__name__,'message':str(error)}
finally:
    stop.set()
    if server and server.poll() is None:
        server.terminate()
        try:server.wait(timeout=10)
        except subprocess.TimeoutExpired:server.kill();server.wait(timeout=10)
    if server_log:server_log.close()
    save('memory-samples.json',ram)
    save('summary.json',{'execution':'COMPLETED_FOUR_RAW_CALLS' if len(results)==4 and not failure else 'INCOMPLETE_OR_BLOCKED','completed_calls':len(results),'maximum_calls':4,'failure':failure,'observed_peak_linux_vmhwm_kb':max([r['vm_hwm_kb'] for r in ram],default=None),'semantic_acceptance':'NOT_ASSESSED','model_promoted':False,'android_samsung':'NOT_TESTED','comparison':'Not exact same-runtime/template/platform ablation of prior Qwen outputs','artifact_excludes_model_weights':True,'source_commit':os.environ.get('GITHUB_SHA')})
if failure:raise SystemExit(1)
