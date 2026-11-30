#!/usr/bin/env python3
"""New bounded thinking-mode ablation; raw outputs never become application answers."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import subprocess
import threading
import time
import urllib.request

ROOT = Path(__file__).resolve().parents[2]
PIN = 'b1b770d90d94cad9e9ea5b993bdbc383a522fb28'
SOURCE_SHA = 'ae8556670b17c25931cd39eb7c95617650eaf6091bbcff206750583ddde1acb4'
BASE = 'http://127.0.0.1:18083'
MAX_TOKENS = 2048
CALL_SECONDS = 210


def sha(path):
    with path.open('rb') as source:
        return hashlib.file_digest(source, 'sha256').hexdigest()


def write(path, data):
    path.write_text(json.dumps(data, ensure_ascii=False, indent=2) + '\n')


def prompt(messages, thinking):
    if any(m['role'] not in ('user', 'assistant') or '<|' in m['content'] for m in messages):
        raise ValueError('SYNTHETIC_MESSAGE_CONTRACT')
    system = json.loads((ROOT / '.github/probes/dialogue-mode-cases.json').read_text())['system']
    value = '<|im_start|>system\n' + system + '<|im_end|>\n'
    for message in messages:
        value += '<|im_start|>' + message['role'] + '\n' + message['content'] + '<|im_end|>\n'
    return value + '<|im_start|>assistant\n<think>\n' + ('' if thinking else '\n</think>\n\n')


def recover_model(cache, manifest, output):
    cache.mkdir(parents=True, exist_ok=True)
    target, partial = cache / 'baseline.gguf', cache / 'baseline.gguf.part'
    if target.exists():
        if target.stat().st_size != manifest['size'] or sha(target) != manifest['sha256']:
            raise RuntimeError('RECOVERED_BASELINE_IDENTITY_INVALID_NO_OVERWRITE')
        write(output / 'model-verification.json', {'cache_reused': True, 'download_bytes': 0, 'manifest': manifest})
        return target
    # V8.2 permits only this missing approved baseline file after local/cache recovery.
    received = 0
    deadline = time.monotonic() + 600
    for attempt in range(4):
        offset = partial.stat().st_size if partial.exists() else 0
        if offset > manifest['size']:
            raise RuntimeError('PARTIAL_BASELINE_OVERSIZED_NO_OVERWRITE')
        if offset == manifest['size']:
            break
        if time.monotonic() >= deadline:
            raise RuntimeError('MISSING_BASELINE_DOWNLOAD_DEADLINE')
        headers = {'Accept-Encoding': 'identity'}
        if offset:
            headers['Range'] = f'bytes={offset}-'
        request = urllib.request.Request(manifest['url'], headers=headers)
        try:
            with urllib.request.urlopen(request, timeout=60) as response:
                remaining = manifest['size'] - offset
                if response.status == 206:
                    match = re.fullmatch(r'bytes (\d+)-(\d+)/(\d+)', response.headers.get('Content-Range', ''))
                    if not match or int(match[1]) != offset or int(match[3]) != manifest['size']:
                        raise RuntimeError('BASELINE_CONTENT_RANGE_INVALID')
                    declared = int(match[2]) - offset + 1
                    if not 0 < declared <= remaining:
                        raise RuntimeError('BASELINE_CONTENT_RANGE_OVERSIZED')
                elif response.status == 200 and offset == 0:
                    declared = remaining
                else:
                    raise RuntimeError('BASELINE_RANGE_IGNORED_BODY_NOT_READ')
                if response.headers.get('Content-Encoding', 'identity') != 'identity' or response.headers.get('Content-Length') != str(declared):
                    raise RuntimeError('BASELINE_RESPONSE_ENCODING_OR_LENGTH')
                count = 0
                with partial.open('ab' if partial.exists() else 'xb') as destination:
                    while count < declared:
                        if time.monotonic() >= deadline:
                            raise TimeoutError('BASELINE_DOWNLOAD_DEADLINE')
                        chunk = response.read(min(1024 * 1024, declared - count))
                        if not chunk:
                            raise TimeoutError('BASELINE_SEGMENT_INTERRUPTED')
                        destination.write(chunk)
                        count += len(chunk)
                        received += len(chunk)
        except (TimeoutError, ConnectionError):
            if attempt == 3:
                raise
    if not partial.exists() or partial.stat().st_size != manifest['size'] or sha(partial) != manifest['sha256']:
        raise RuntimeError('BASELINE_COMPLETE_SIZE_OR_SHA_MISMATCH')
    partial.rename(target)
    write(output / 'model-verification.json', {'cache_reused': False, 'download_bytes': received, 'manifest': manifest})
    return target


def verify_runtime(runtime, cpu):
    wanted = {'llama_commit': PIN, 'source_sha256': SOURCE_SHA, 'cpu_key': cpu,
              'flags': 'release-native-cpu-no-gpu-no-ui-openssl-off-connect-off-v1'}
    if not runtime.is_dir() or not (runtime / 'identity.json').is_file():
        raise RuntimeError('COMPATIBLE_NATIVE_RUNTIME_CACHE_MISSING_NO_REBUILD')
    if json.loads((runtime / 'identity.json').read_text()) != wanted:
        raise RuntimeError('COMPATIBLE_NATIVE_RUNTIME_IDENTITY_INVALID')
    hashes = json.loads((runtime / 'checksums.json').read_text())
    if 'bin/llama-server' not in hashes:
        raise RuntimeError('RUNTIME_SERVER_CHECKSUM_MISSING')
    for relative, digest in hashes.items():
        path = (runtime / relative).resolve()
        if not path.is_relative_to(runtime.resolve()) or sha(path) != digest:
            raise RuntimeError('RUNTIME_CACHE_HASH_INVALID')
    return runtime / 'bin/llama-server', wanted


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--validate-only', action='store_true')
    args = parser.parse_args()
    cases = json.loads((ROOT / '.github/probes/dialogue-mode-cases.json').read_text())
    assert len(cases['cases']) == 2
    requests = []
    for case in cases['cases']:
        for thinking in (False, True):
            requests.append({'id': case['id'] + ('-thinking' if thinking else '-nonthinking'), 'case_id': case['id'],
                             'thinking': thinking, 'prompt': prompt(case['messages'], thinking),
                             'n_predict': MAX_TOKENS, 'temperature': 0, 'seed': 42, 'top_k': 20, 'top_p': 1,
                             'min_p': 0, 'repeat_penalty': 1, 'presence_penalty': 0, 'cache_prompt': False,
                             'stream': True})
    for first, second in zip(requests[::2], requests[1::2]):
        assert first['prompt'].endswith('<think>\n\n</think>\n\n')
        assert first['prompt'][:-len('\n</think>\n\n')] == second['prompt']
        assert {k: v for k, v in first.items() if k not in ('id', 'thinking', 'prompt')} == {k: v for k, v in second.items() if k not in ('id', 'thinking', 'prompt')}
    if args.validate_only:
        print(json.dumps({'calls': len(requests), 'equal_budget': MAX_TOKENS, 'paired_difference': 'closed versus open thinking suffix only', 'network_requests': 0}))
        return 0
    if os.environ.get('GITHUB_ACTIONS') != 'true' or os.environ.get('GITHUB_REPOSITORY') != 'najeebhtamy3w-dev/makeup-house-ai-advisor' or os.environ.get('GITHUB_REF') != 'refs/heads/work-v32-unified-scientific-core':
        raise RuntimeError('AUTHORIZED_CI_ONLY')
    output = ROOT / 'artifacts/dialogue-mode'
    output.mkdir(parents=True, exist_ok=True)
    if (output / 'requests.jsonl').exists() or (output / 'responses.jsonl').exists():
        raise RuntimeError('REFUSE_RERUN_OR_OVERWRITE_FROZEN_EXPERIMENT')
    write(output / 'protocol.json', {'source_commit': os.environ['GITHUB_SHA'], 'hypothesis': 'Model-native thinking may improve retention of scoped corrections and ingredient constraints relative to forced closed thinking',
          'calls': 4, 'output_tokens_each': MAX_TOKENS, 'timeout_seconds_each': CALL_SECONDS, 'sampling': 'matched greedy seed42',
          'prompt_delta': 'Only assistant generation suffix opens/closes thinking; no /think or /no_think text',
          'prior_controls_not_repeated': ['grammar removal', 'official nonthinking sampling', 'native token/logit parity', 'authority rewrite', 'context-only wording', 'cosmetic-domain sentence', 'model comparisons'],
          'template_source': 'docs/v3.2/native-grounded-dialogue-v64-evidence/embedded-qwen35-2b-template.jinja',
          'template_sha256': sha(ROOT / 'docs/v3.2/native-grounded-dialogue-v64-evidence/embedded-qwen35-2b-template.jinja'),
          'known_upstream_limit': 'Saved official README warns Qwen3.5-2B thinking can loop. Length or timeout is not semantic success.',
          'no_automatic_semantic_score': True, 'model_promoted': False, 'production_changed': False,
          'limits': 'Two development inputs, greedy rather than recommended stochastic thinking settings, equal finite caps; cannot generalize to broad intelligence or Android.'})
    write(output / 'cases-before-run.json', cases)
    (output / 'requests.jsonl').write_text(''.join(json.dumps(r, ensure_ascii=False) + '\n' for r in requests))
    server = None
    log = None
    completed = 0
    error = None
    local = urllib.request.build_opener(urllib.request.ProxyHandler({}))
    try:
        runtime = Path(os.environ['DIALOGUE_RUNTIME_CACHE'])
        if not runtime.exists():
            import importlib.util
            spec = importlib.util.spec_from_file_location('dialogue_runtime', ROOT / '.github/probes/dialogue-runtime.py')
            helper = importlib.util.module_from_spec(spec)
            spec.loader.exec_module(helper)
            helper.recover(runtime, os.environ['DIALOGUE_CPU_KEY'], output)
        binary, identity = verify_runtime(runtime, os.environ['DIALOGUE_CPU_KEY'])
        write(output / 'runtime-verification.json', {'identity': identity, 'server_sha256': sha(binary), 'reused': True})
        manifest = json.loads((ROOT / 'native/model-manifest.json').read_text())
        model = recover_model(Path(os.environ['DIALOGUE_MODEL_CACHE']), manifest, output)
        env = dict(os.environ, LD_LIBRARY_PATH=str(runtime / 'bin'))
        command = [str(binary), '-m', str(model), '--host', '127.0.0.1', '--port', '18083', '--ctx-size', '4096', '--parallel', '1', '--threads', '2', '--threads-batch', '2', '--n-gpu-layers', '0', '--no-webui']
        write(output / 'server-command.json', command)
        log = (output / 'server.log').open('w')
        server = subprocess.Popen(command, stdout=log, stderr=subprocess.STDOUT, env=env)
        started = time.monotonic()
        while time.monotonic() - started < 120:
            if server.poll() is not None:
                raise RuntimeError('NATIVE_SERVER_EXITED_DURING_LOAD')
            try:
                with local.open(BASE + '/health', timeout=2) as response:
                    if response.status == 200:
                        break
            except OSError:
                time.sleep(.5)
        else:
            raise RuntimeError('NATIVE_SERVER_LOAD_TIMEOUT')
        for request in requests:
            payload = {k: v for k, v in request.items() if k not in ('id', 'case_id', 'thinking')}
            http = urllib.request.Request(BASE + '/completion', data=json.dumps(payload).encode(), headers={'Content-Type': 'application/json'})
            deadline = time.monotonic() + CALL_SECONDS
            timer = threading.Timer(CALL_SECONDS, server.kill)
            timer.start()
            text = ''
            last = None
            try:
                with local.open(http, timeout=CALL_SECONDS) as response, (output / (request['id'] + '-events.jsonl')).open('x') as events:
                    for line in response:
                        if time.monotonic() > deadline:
                            raise TimeoutError('CALL_WALL_TIMEOUT')
                        if not line.startswith(b'data: '):
                            continue
                        value = json.loads(line[6:])
                        events.write(json.dumps(value, ensure_ascii=False) + '\n')
                        events.flush()
                        text += value.get('content', '')
                        last = value
                        if value.get('stop'):
                            break
            finally:
                timer.cancel()
            thinking = request['thinking']
            separated = '</think>' in text
            final = text.split('</think>', 1)[1].strip() if thinking and separated else (text if not thinking else None)
            stopped_limit = bool(last and (last.get('stopped_limit') or last.get('stop_type') == 'limit'))
            finish_reason = 'length' if stopped_limit else ('stop' if last and last.get('stop') else 'incomplete')
            record = {'id': request['id'], 'case_id': request['case_id'], 'thinking': thinking, 'raw': text, 'final_text': final,
                      'closed_thinking': separated if thinking else True, 'last_event': last,
                      'finish_reason': finish_reason,
                      'execution': 'LENGTH_LIMIT_NOT_ACCEPTED' if stopped_limit else ('STOPPED' if finish_reason == 'stop' else 'INCOMPLETE'),
                      'semantic_acceptance': 'NOT_ASSESSED'}
            with (output / 'responses.jsonl').open('a') as destination:
                destination.write(json.dumps(record, ensure_ascii=False) + '\n')
            completed += 1
    except Exception as failure:
        error = {'type': type(failure).__name__, 'reason': str(failure) if isinstance(failure, RuntimeError) else 'BOUNDED_PROBE_INTERRUPTED_SEE_TYPE'}
    finally:
        if server is not None and server.poll() is None:
            server.terminate()
            try:
                server.wait(timeout=10)
            except subprocess.TimeoutExpired:
                server.kill()
                server.wait()
        if log is not None:
            log.close()
        write(output / 'summary.json', {'execution': 'COMPLETED_FOUR_CALLS' if completed == 4 and error is None else 'INCOMPLETE_OR_BLOCKED',
              'completed_calls': completed, 'error': error, 'semantic_acceptance': 'NOT_ASSESSED', 'model_promoted': False,
              'application_prompt_changed': False, 'android_samsung': 'NOT_TESTED', 'weights_in_artifact': False})
        print((output / 'summary.json').read_text())
    return 0 if completed == 4 and error is None else 1


if __name__ == '__main__':
    raise SystemExit(main())
