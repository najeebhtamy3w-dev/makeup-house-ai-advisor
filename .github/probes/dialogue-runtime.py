"""Recover only a missing pinned Host executable after a documented cache miss."""
import hashlib,json,os,pathlib,shutil,subprocess,tarfile,urllib.request
PIN='b1b770d90d94cad9e9ea5b993bdbc383a522fb28'
SHA='ae8556670b17c25931cd39eb7c95617650eaf6091bbcff206750583ddde1acb4'
def recover(runtime,cpu,output):
 if runtime.exists():return
 if os.environ.get('GITHUB_ACTIONS')!='true':raise RuntimeError('CI_RECOVERY_ONLY')
 temp=pathlib.Path(os.environ['RUNNER_TEMP'])/'dialogue-missing-runtime';temp.mkdir(exist_ok=True)
 archive=temp/'llama.tar.gz'
 if not archive.exists():
  with urllib.request.urlopen(f'https://codeload.github.com/ggml-org/llama.cpp/tar.gz/{PIN}',timeout=90) as source,archive.open('xb') as target:shutil.copyfileobj(source,target,1024*1024)
 with archive.open('rb') as handle:
  if hashlib.file_digest(handle,'sha256').hexdigest()!=SHA:raise RuntimeError('PINNED_RUNTIME_SOURCE_HASH')
 source=temp/('llama.cpp-'+PIN)
 if not source.exists():
  with tarfile.open(archive) as tar:tar.extractall(temp,filter='data')
 build=temp/'build'
 commands=[['cmake','-S',str(source),'-B',str(build),'-DCMAKE_BUILD_TYPE=Release','-DGGML_NATIVE=ON','-DGGML_CUDA=OFF','-DGGML_VULKAN=OFF','-DLLAMA_BUILD_TESTS=OFF','-DLLAMA_BUILD_EXAMPLES=OFF','-DLLAMA_BUILD_APP=OFF','-DLLAMA_BUILD_TOOLS=ON','-DLLAMA_BUILD_SERVER=ON','-DLLAMA_BUILD_UI=OFF','-DLLAMA_USE_PREBUILT_UI=OFF','-DLLAMA_OPENSSL=OFF','-DLLAMA_CONNECT=OFF'],['cmake','--build',str(build),'--target','llama-server','--parallel','2']]
 for i,command in enumerate(commands):
  with (output/f'runtime-recovery-{i}.log').open('wb') as log:subprocess.run(command,stdout=log,stderr=subprocess.STDOUT,check=True,timeout=900)
 runtime.mkdir(parents=True)
 shutil.copytree(build/'bin',runtime/'bin');shutil.copy2(source/'LICENSE',runtime/'LICENSE')
 identity={'llama_commit':PIN,'source_sha256':SHA,'cpu_key':cpu,'flags':'release-native-cpu-no-gpu-no-ui-openssl-off-connect-off-v1'}
 (runtime/'identity.json').write_text(json.dumps(identity,indent=2)+'\n')
 hashes={}
 for path in runtime.rglob('*'):
  if path.is_file():
   with path.open('rb') as handle:hashes[str(path.relative_to(runtime))]=hashlib.file_digest(handle,'sha256').hexdigest()
 (runtime/'checksums.json').write_text(json.dumps(hashes,indent=2)+'\n')
 (output/'runtime-recovery.json').write_text(json.dumps({'reason':'Run46388116894 confirmed compatible runtime cache missing; zero inference calls ran','source_pin':PIN,'source_sha256':SHA,'commands':commands,'model_downloaded_by_runtime_recovery':False},indent=2)+'\n')
