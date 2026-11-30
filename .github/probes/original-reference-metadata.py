#!/usr/bin/env python3
"""Resolve immutable original HF assets and a pinned independent runtime. NO WEIGHTS."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import tarfile
import urllib.request

ROOT = Path(__file__).resolve().parents[2]
PINS = json.loads((Path(__file__).with_name('original-reference-pins.json')).read_text())
OUTPUT = ROOT / 'artifacts/original-reference-metadata'
CACHE = Path(os.environ.get('ORIGINAL_REFERENCE_METADATA_CACHE', str(Path.home() / '.cache/makeup-house-probes/original-reference-metadata-v1')))
MAX_METADATA = 2 * 1024 * 1024
MAX_SOURCE_ARCHIVE = 128 * 1024 * 1024
SMALL_FILES = {'config.json': 128*1024, 'tokenizer_config.json': 1024*1024, 'model.safetensors.index.json': 512*1024, 'chat_template.jinja': 256*1024, 'preprocessor_config.json': 128*1024, 'processor_config.json': 128*1024, 'generation_config.json': 128*1024}


def digest(path):
    with path.open('rb') as handle:
        return hashlib.file_digest(handle, 'sha256').hexdigest()


def save(name, data):
    OUTPUT.mkdir(parents=True, exist_ok=True)
    (OUTPUT / name).write_text(json.dumps(data, ensure_ascii=False, indent=2) + '\n')


def bounded_get(url, limit):
    if not url.startswith('https://'):
        raise RuntimeError('HTTPS_REQUIRED')
    request = urllib.request.Request(url, headers={'Accept-Encoding': 'identity', 'User-Agent': 'MakeupHouse-Original-Reference-Metadata/1'})
    with urllib.request.urlopen(request, timeout=90) as response:
        if response.status != 200 or response.headers.get('Content-Encoding', 'identity') != 'identity':
            raise RuntimeError('INVALID_METADATA_RESPONSE')
        declared = response.headers.get('Content-Length')
        if declared and (not declared.isdigit() or int(declared) > limit):
            raise RuntimeError('METADATA_TOO_LARGE_BODY_NOT_READ')
        data = bytearray()
        while True:
            chunk = response.read(min(65536, limit + 1 - len(data)))
            if not chunk:
                break
            data.extend(chunk)
            if len(data) > limit:
                raise RuntimeError('METADATA_BYTE_CAP')
        if declared is not None and len(data) != int(declared):
            raise RuntimeError('METADATA_TRUNCATED')
        return bytes(data)


def identity(data, item):
    if len(data) != item['size']:
        raise RuntimeError('METADATA_ASSET_SIZE_MISMATCH')
    if item.get('lfs'):
        if hashlib.sha256(data).hexdigest() != item['lfs']['sha256']:
            raise RuntimeError('METADATA_ASSET_LFS_SHA_MISMATCH')
    elif hashlib.sha1(b'blob ' + str(len(data)).encode() + b'\0' + data).hexdigest() != item['blobId']:
        raise RuntimeError('METADATA_ASSET_GIT_BLOB_MISMATCH')


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--validate-only', action='store_true')
    args = parser.parse_args()
    assert re.fullmatch('[a-f0-9]{40}', PINS['original_revision'])
    assert re.fullmatch('[a-f0-9]{40}', PINS['transformers_commit'])
    assert 'model.safetensors' not in SMALL_FILES and 'tokenizer.json' not in SMALL_FILES
    if args.validate_only:
        print(json.dumps({'metadata_only': True, 'model_weight_downloads': 0, 'model_inference_calls': 0, 'small_asset_allowlist': list(SMALL_FILES)}))
        return 0
    if os.environ.get('GITHUB_ACTIONS') != 'true' or os.environ.get('GITHUB_REPOSITORY') != 'najeebhtamy3w-dev/makeup-house-ai-advisor' or os.environ.get('GITHUB_REF') != 'refs/heads/work-v32-unified-scientific-core':
        raise RuntimeError('AUTHORIZED_METADATA_CI_ONLY')
    OUTPUT.mkdir(parents=True, exist_ok=True)
    CACHE.mkdir(parents=True, exist_ok=True)
    repo, revision = PINS['original_repository'], PINS['original_revision']
    raw = bounded_get(f'https://huggingface.co/api/models/{repo}/revision/{revision}?blobs=true', MAX_METADATA)
    metadata = json.loads(raw)
    if metadata.get('sha') != revision or metadata.get('id') != repo:
        raise RuntimeError('ORIGINAL_REPOSITORY_OR_REVISION_MISMATCH')
    (OUTPUT / 'original-repository-metadata.json').write_bytes(raw)
    entries = metadata.get('siblings', [])
    inventory = []
    for item in entries:
        name = item['rfilename']
        if name.endswith('.safetensors') or name in SMALL_FILES or name in ('tokenizer.json', 'vocab.json', 'merges.txt'):
            if not isinstance(item.get('size'), int) or item['size'] < 0:
                raise RuntimeError('ASSET_SIZE_UNAVAILABLE')
            lfs = item.get('lfs')
            if name.endswith('.safetensors') and (not lfs or not re.fullmatch('[a-f0-9]{64}', lfs.get('sha256', ''))):
                raise RuntimeError('WEIGHT_SHA256_UNAVAILABLE')
            inventory.append({'file': name, 'bytes': item['size'], 'git_blob': item.get('blobId'), 'recorded_lfs_sha256': lfs.get('sha256') if lfs else None, 'weight_bytes_downloaded': 0, 'full_file_bytes_verified': False})
    fetched = []
    configuration = None
    index_metadata = None
    for name, limit in SMALL_FILES.items():
        item = next((x for x in entries if x['rfilename'] == name), None)
        if item is None:
            continue
        if item['size'] > limit:
            raise RuntimeError('ALLOWLIST_ASSET_EXCEEDS_LIMIT')
        # Deliberately only the exact allowlist above; no index-referenced weight is fetched.
        data = bounded_get(f'https://huggingface.co/{repo}/resolve/{revision}/{name}', limit)
        identity(data, item)
        (OUTPUT / ('original-' + name.replace('/', '_'))).write_bytes(data)
        fetched.append({'file': name, 'bytes': len(data), 'sha256': hashlib.sha256(data).hexdigest(), 'git_blob_verified': not bool(item.get('lfs'))})
        if name == 'config.json':
            configuration = json.loads(data)
        elif name == 'model.safetensors.index.json':
            index_metadata = json.loads(data)
    if configuration is None:
        raise RuntimeError('ORIGINAL_CONFIGURATION_UNAVAILABLE')
    # The source archive is code only, and is cached separately from model assets.
    archive = CACHE / ('transformers-' + PINS['transformers_commit'] + '.tar.gz')
    reused = archive.exists()
    if not reused:
        code = bounded_get('https://codeload.github.com/huggingface/transformers/tar.gz/' + PINS['transformers_commit'], MAX_SOURCE_ARCHIVE)
        with archive.open('xb') as target:
            target.write(code)
    if archive.stat().st_size > MAX_SOURCE_ARCHIVE:
        raise RuntimeError('CACHED_SOURCE_ARCHIVE_OVERSIZED')
    with tarfile.open(archive) as tar:
        verified_code = []
        for relative, expected in PINS['transformers_inspected_git_blobs'].items():
            member = tar.getmember('transformers-' + PINS['transformers_commit'] + '/' + relative)
            if not member.isfile() or member.size > MAX_METADATA:
                raise RuntimeError('SOURCE_FILE_TYPE_OR_SIZE')
            handle = tar.extractfile(member)
            if handle is None:
                raise RuntimeError('SOURCE_FILE_UNREADABLE')
            data = handle.read(MAX_METADATA + 1)
            if hashlib.sha1(b'blob ' + str(len(data)).encode() + b'\0' + data).hexdigest() != expected:
                raise RuntimeError('PINNED_TRANSFORMERS_SOURCE_BLOB_MISMATCH')
            verified_code.append({'path': relative, 'git_blob': expected, 'sha256': hashlib.sha256(data).hexdigest()})
    weights = [x for x in inventory if x['file'].endswith('.safetensors')]
    total = sum(x['bytes'] for x in weights)
    largest = max((x['bytes'] for x in weights), default=0)
    if not weights:
        raise RuntimeError('NO_ORIGINAL_SAFETENSORS_INVENTORY')
    text = configuration.get('text_config', configuration)
    physical_ram = os.sysconf('SC_PAGE_SIZE') * os.sysconf('SC_PHYS_PAGES')
    report = {'status': 'METADATA_RESOLVED_NO_WEIGHT_EXECUTION', 'source_commit': os.environ.get('GITHUB_SHA'), 'original_repository': repo, 'original_revision': revision,
              'original_architectures': configuration.get('architectures'), 'original_model_type': configuration.get('model_type'), 'text_model_type': text.get('model_type'), 'text_layers': text.get('num_hidden_layers'), 'text_hidden_size': text.get('hidden_size'), 'vocabulary_size': text.get('vocab_size'), 'stored_dtype': configuration.get('dtype', configuration.get('torch_dtype')), 'assets': inventory, 'verified_small_assets': fetched,
              'weight_file_count': len(weights), 'weight_file_bytes': total, 'largest_weight_file_bytes': largest, 'index_total_size': index_metadata.get('metadata', {}).get('total_size') if index_metadata else None,
              'transformers_commit': PINS['transformers_commit'], 'transformers_archive_sha256': digest(archive), 'transformers_archive_bytes': archive.stat().st_size, 'transformers_archive_cache_reused': reused, 'verified_code': verified_code, 'transformers_support': 'Architectural source and pure torch fallbacks present; runtime not executed',
              'cpu_resource_assessment': {'runner_physical_ram': physical_ram, 'float32_weight_estimate': total * 2, 'conservative_float32_load_plus_runtime_estimate': total * 2 + largest + 2*1024**3, 'estimate_limits': 'Assumes stored BF16/F16; includes entire vision/language checkpoint. Exact dtype, sharding/loading peak, activations and CPU kernel support require validation; no speed or fit claim.', 'android_acceptance': False},
              'model_weights_downloaded': 0, 'model_inference_calls': 0, 'next': 'Assess hashes/config/runtime resource fit, then implement at most two original-reference nonthinking calls reusing frozen baseline requests and outputs. No new GGUF generation. No production changes.'}
    save('inventory-and-resource-assessment.json', report)
    print(json.dumps({k: report[k] for k in ['status', 'original_revision', 'weight_file_count', 'weight_file_bytes', 'transformers_commit', 'transformers_archive_sha256', 'model_weights_downloaded', 'model_inference_calls', 'cpu_resource_assessment']}, indent=2))
    return 0


if __name__ == '__main__':
    try:
        raise SystemExit(main())
    except Exception as error:
        save('failure.json', {'status': 'BLOCKED_METADATA_ONLY', 'error_type': type(error).__name__, 'reason': str(error) if isinstance(error, RuntimeError) else 'METADATA_REQUEST_OR_PARSE_FAILED', 'model_weights_downloaded': 0, 'model_inference_calls': 0})
        raise
