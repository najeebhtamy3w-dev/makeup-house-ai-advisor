#!/usr/bin/env bash
set -euo pipefail
out="$PWD/artifacts/direct-asset-focused"
mkdir -p "$out"
export JAVA_HOME="${JAVA_HOME_21_X64:?Java 21 required}"
export PATH="$JAVA_HOME/bin:$PATH"
trap 'cp -r tests/android-provider/target/surefire-reports "$out/" 2>/dev/null || true' EXIT
if [[ "${MH_DIRECT_NATIVE_ONLY:-0}" != "1" ]]; then
  timeout --signal=TERM --kill-after=10s 180s mvn -B -f tests/android-provider/pom.xml -Dtest=DirectAssetLeaseTest test 2>&1 | tee "$out/provider-tests.log"
fi
task_dir="${RUNNER_TEMP:?Runner temporary directory required}/mh-direct-focused"
mkdir -p "$task_dir/source"
curl --fail --location --connect-timeout 15 --max-time 90 --retry 2 --retry-max-time 120 --output "$task_dir/llama.tar.gz" https://codeload.github.com/ggml-org/llama.cpp/tar.gz/b1b770d90d94cad9e9ea5b993bdbc383a522fb28
printf '%s  %s\n' ae8556670b17c25931cd39eb7c95617650eaf6091bbcff206750583ddde1acb4 "$task_dir/llama.tar.gz" | sha256sum -c -
tar -xzf "$task_dir/llama.tar.gz" -C "$task_dir/source" --strip-components=1
cmake -S native -B "$task_dir/build" -DLLAMA_SOURCE_DIR="$task_dir/source" -DCMAKE_BUILD_TYPE=Release 2>&1 | tee "$out/native-configure.log"
timeout --signal=TERM --kill-after=10s 360s cmake --build "$task_dir/build" --target mh_runtime -j2 2>&1 | tee "$out/native-build.log"
python3 - "$out" <<'PY'
import json,os,pathlib,sys,xml.etree.ElementTree as ET
out=pathlib.Path(sys.argv[1]);reports=list(pathlib.Path('tests/android-provider/target/surefire-reports').glob('TEST-*DirectAssetLeaseTest.xml'))
native_only=os.environ.get('MH_DIRECT_NATIVE_ONLY')=='1'
if not native_only:
 assert len(reports)==1
 s=ET.parse(reports[0]).getroot();assert int(s.get('tests'))==4 and all(int(s.get(k,'0'))==0 for k in ['errors','failures','skipped'])
(out/'result.json').write_text(json.dumps({'source_commit':os.environ['GITHUB_SHA'],'run_id':os.environ['GITHUB_RUN_ID'],'descriptor_tests':('BLOCKED_MAVEN_CENTRAL_HTTP_429_NOT_RUN' if native_only else '4/4 PASS'),'native_host_compile':'PASS','android_compile':'NOT_RUN_FOR_THIS_SOURCE','real_model_fd_generation':'NOT_TESTED','samsung':'NOT_TESTED','model_downloads':0,'apk_builds':0,'scope':'Focused verification; does not grant intelligence or field acceptance'},indent=2)+'\n')
PY
