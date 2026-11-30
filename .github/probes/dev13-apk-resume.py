#!/usr/bin/env python3
"""Resume packaging only after matching real prior checks to unchanged source."""
import json,os,pathlib,re,shutil,subprocess,tempfile
ROOT=pathlib.Path(__file__).resolve().parents[2]
BASE='abf547156c9a827918e9adee81ad37127df97b22'
SCOPE=['android','native','client','server','shared','public','mobile','web','tests','scripts','package.json','package-lock.json','tsconfig.json','capacitor.config.ts']
SKIP=[
 'npm test 2>&1 | tee "$OUTPUT/logs/tests.log"',
 'bash scripts/test-resumable-download.sh 2>&1 | tee "$OUTPUT/logs/resumable-download-tests.log"',
 'bash scripts/test-offline-import.sh 2>&1 | tee "$OUTPUT/logs/offline-import-tests.log"',
 'python3 -m unittest discover -s tests -p \'test_*.py\' -v 2>&1 | tee "$OUTPUT/logs/ocr-integrity-tests.log"',
 'npm run typecheck 2>&1 | tee "$OUTPUT/logs/typecheck.log"',
 'node --no-warnings --import tsx scripts/probe-licensed-source.mts --online-probe "$OUTPUT" 2>&1 | tee "$OUTPUT/logs/source-findings-live.log"',
 'bash scripts/test-direct-provider.sh "$OUTPUT"',
 'cmake -S native -B "$TASK_TEMP/direct-host-build" -DLLAMA_SOURCE_DIR="$MH_LLAMA_SOURCE_DIR" -DCMAKE_BUILD_TYPE=Release 2>&1 | tee "$OUTPUT/logs/direct-native-host-configure.log"',
 'cmake --build "$TASK_TEMP/direct-host-build" --target mh_runtime -j2 2>&1 | tee "$OUTPUT/logs/direct-native-host-build.log"',
]
def source_changes_allowed(changed):
 return all(p.startswith('.github/') or p.startswith('docs/') or p=='RESUME_INSTRUCTIONS.md' for p in changed)
def reuse_script(source):
 for command in SKIP:
  if source.count(command)!=1:raise RuntimeError('CHECK_BOUNDARY_NOT_UNIQUE')
  source=source.replace(command,': # Reused verified source-matched evidence; see REUSED_VERIFICATION.json',1)
 return source
def main():
 if os.environ.get('GITHUB_ACTIONS')!='true' or os.environ.get('GITHUB_REPOSITORY')!='najeebhtamy3w-dev/makeup-house-ai-advisor' or os.environ.get('GITHUB_REF')!='refs/heads/work-v32-unified-scientific-core':raise RuntimeError('AUTHORIZED_ENGINEERING_CI_ONLY')
 prior=pathlib.Path(os.environ['MH_PRIOR_VERIFIED_EVIDENCE'])
 tests=(prior/'logs/tests.log').read_text();pipeline=(prior/'logs/pipeline.log').read_text()
 if not all(re.search(r'\b'+label+r'\s+'+value+r'\s*$',tests,re.M) for label,value in [('tests','407'),('pass','407'),('fail','0')]):raise RuntimeError('PRIOR_407_PASS_EVIDENCE_REQUIRED')
 if 'Too Many Requests' not in pipeline or 'BUILD FAILED' not in pipeline or 'Built target mh_runtime' not in pipeline:raise RuntimeError('PRIOR_FAILURE_BOUNDARY_NOT_GRADLE_429')
 if 'tsc --noEmit' not in (prior/'logs/typecheck.log').read_text():raise RuntimeError('PRIOR_TYPECHECK_EVIDENCE_REQUIRED')
 subprocess.run(['git','fetch','--depth=1','origin',BASE],cwd=ROOT,check=True,stdout=subprocess.DEVNULL)
 changed=subprocess.check_output(['git','diff','--name-only',BASE,'HEAD'],cwd=ROOT,text=True).splitlines()
 if not source_changes_allowed(changed):raise RuntimeError('APPLICATION_SOURCE_DIFFERS_FROM_VERIFIED_407_BASE')
 subprocess.run(['git','diff','--exit-code',BASE,'HEAD','--',*SCOPE],cwd=ROOT,check=True)
 script=ROOT/'scripts/ci-v32-build.sh';source=script.read_text()
 if subprocess.check_output(['git','show',BASE+':scripts/ci-v32-build.sh'],cwd=ROOT)!=script.read_bytes():raise RuntimeError('BUILD_SCRIPT_CHANGED_UNREVIEWED_SKIP')
 source=reuse_script(source)
 output=ROOT/'artifacts/v3.2-ci';output.mkdir(parents=True,exist_ok=True)
 for relative in ['logs/tests.log','logs/resumable-download-tests.log','logs/offline-import-tests.log','logs/ocr-integrity-tests.log','logs/typecheck.log','logs/direct-native-host-configure.log','logs/direct-native-host-build.log','DIRECT_PROVIDER_STATUS.json']:
  original=prior/relative
  if not original.is_file():raise RuntimeError('PRIOR_CHECK_RESULT_MISSING_'+relative)
  target=output/relative;target.parent.mkdir(parents=True,exist_ok=True);shutil.copy2(original,target)
 report={'status':'REUSED_EXACT_SOURCE_CHECKS_PACKAGING_FRESH','prior_source':BASE,'current_source':os.environ['GITHUB_SHA'],'prior_run':46429223534,'prior_artifact':15384237490,'software_tests':407,'software_tests_reexecuted':False,'source_scope':SCOPE,'old_build_result':'FAILED_MAVEN_CENTRAL_HTTP429_BEFORE_APK','fresh_checks':['Android Gradle compilation/packaging','APK identity','pinned Debug certificate','ZIP/ELF16KB alignment','source archive hash'],'not_reused':['oldAPK','oldsignaturecheck'],'provider_status_reused_as_reported':json.loads((output/'DIRECT_PROVIDER_STATUS.json').read_text()),'production_signing':False}
 (output/'REUSED_VERIFICATION.json').write_text(json.dumps(report,indent=2)+'\n')
 handle,name=tempfile.mkstemp(prefix='.dev13-resume-',suffix='.sh',dir=ROOT/'scripts');os.close(handle);path=pathlib.Path(name)
 try:
  path.write_text(source);subprocess.run(['bash',str(path)],cwd=ROOT,check=True)
 finally:path.unlink(missing_ok=True)
if __name__=='__main__':main()
