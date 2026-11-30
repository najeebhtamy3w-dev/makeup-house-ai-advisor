#!/usr/bin/env python3
"""Bounded read-only tensor-row falsification. No inference/full-asset fetch/quality acceptance."""
import argparse
import hashlib
import json
import math
import pathlib
import re
import struct
import time
import urllib.error
import urllib.parse
import urllib.request

ROOT = pathlib.Path(__file__).resolve().parents[2]
EVIDENCE = ROOT / 'docs/v3.2/v68-semantic'
BUDGET = 2 * 1024 * 1024
DATA_START = 6833600  # Conditional locator; must be validated from the full tensor directory.
DIRECTORY_WINDOW = 128 * 1024
ORIGINAL_SIZE = 470641600
GGUF_SIZE = 242360000
POSITION_KEY = 'embeddings.position_embeddings.weight'


class ProbeError(Exception):
    pass


class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, request, fp, code, msg, headers, new_url):
        return None  # Never let urllib read a redirect response body.


def https_url(url):
    parsed = urllib.parse.urlsplit(url)
    if parsed.scheme != 'https' or not parsed.hostname or parsed.username or parsed.password:
        raise ProbeError('HTTPS_ONLY_REDIRECT_OR_SOURCE')
    return url


class RangeReader:
    def __init__(self, output, opener=None):
        self.output = pathlib.Path(output)
        self.output.mkdir(parents=True, exist_ok=True)
        self.opener = opener or urllib.request.build_opener(NoRedirect())
        self.consumed = 0
        self.requests = 0
        self.records = []
        self.deadline = time.monotonic() + 180

    def checkpoint(self):
        (self.output / 'ranges.json').write_text(json.dumps({
            'body_bytes_received': self.consumed, 'hard_body_cap': BUDGET,
            'requests': self.requests, 'ranges': self.records,
            'full_file_sha_verified': False,
        }, indent=2) + '\n')

    def read(self, source, start, length, label):
        total = source['size']
        if start < 0 or length < 1 or start + length > total or length > BUDGET - self.consumed:
            raise ProbeError('RANGE_BOUNDS_OR_BUDGET')
        end = start + length - 1
        current = https_url(source['url'])
        response = None
        for redirects in range(9):
            if self.requests >= 64 or time.monotonic() >= self.deadline:
                raise ProbeError('REQUEST_OR_TIME_LIMIT')
            self.requests += 1
            request = urllib.request.Request(current, headers={
                'Range': f'bytes={start}-{end}', 'Accept-Encoding': 'identity',
                'User-Agent': 'MakeupHouse-E5-Position-Falsification/1.0',
            })
            try:
                response = self.opener.open(request, timeout=20)
            except urllib.error.HTTPError as error:
                if error.code in (301, 302, 303, 307, 308):
                    location = error.headers.get('Location')
                    error.close()  # Body is deliberately NOT read.
                    if not location or redirects == 8:
                        raise ProbeError('REDIRECT_LIMIT_OR_LOCATION')
                    current = https_url(urllib.parse.urljoin(current, location))
                    continue
                code = error.code
                error.close()
                raise ProbeError(f'HTTP_{code}_BODY_NOT_READ') from None
            break
        if response is None:
            raise ProbeError('NO_RANGE_RESPONSE')
        try:
            # Reject HTTP200, compression, chunking and bad totals BEFORE the first body read.
            if response.getcode() != 206:
                raise ProbeError(f'HTTP_{response.getcode()}_BODY_NOT_READ')
            wanted = f'bytes {start}-{end}/{total}'
            if response.headers.get('Content-Range') != wanted:
                raise ProbeError('CONTENT_RANGE_MISMATCH_BODY_NOT_READ')
            if response.headers.get('Content-Encoding', 'identity').lower() != 'identity':
                raise ProbeError('ENCODING_BODY_NOT_READ')
            if response.headers.get('Transfer-Encoding'):
                raise ProbeError('TRANSFER_ENCODING_BODY_NOT_READ')
            if response.headers.get('Content-Length') != str(length):
                raise ProbeError('CONTENT_LENGTH_MISMATCH_BODY_NOT_READ')
            data = bytearray()
            while len(data) < length:
                if time.monotonic() >= self.deadline:
                    raise ProbeError('READ_TIME_LIMIT')
                allowance = min(8192, length - len(data), BUDGET - self.consumed)
                if allowance < 1:
                    raise ProbeError('BODY_BUDGET_EXHAUSTED')
                chunk = response.read(allowance)
                self.consumed += len(chunk)
                if len(chunk) > allowance or self.consumed > BUDGET:
                    raise ProbeError('OVERSIZED_BODY')
                if not chunk:
                    raise ProbeError('SHORT_RANGE_BODY')
                data.extend(chunk)
            # With exact Content-Length, urllib's HTTP stream is framed at this boundary.
            # No extra body is requested, including at the hard cumulative budget boundary.
            value = bytes(data)
            (self.output / f'{label}.bin').write_bytes(value)
            self.records.append({'label': label, 'source': source['id'], 'start': start,
                                 'length': length, 'total': total, 'status': 206,
                                 'content_range': wanted, 'fragment_sha256': hashlib.sha256(value).hexdigest()})
            return value
        finally:
            response.close()
            self.checkpoint()


def load_pin(filename, asset, expected_size):
    metadata = json.loads((EVIDENCE / filename).read_text())
    revision = metadata['sha']
    repository = metadata['id']
    if not re.fullmatch(r'[a-f0-9]{40}', revision) or not re.fullmatch(r'[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+', repository):
        raise ProbeError('INVALID_SAVED_IMMUTABLE_PIN')
    matches = [item for item in metadata['siblings'] if item['rfilename'] == asset]
    if len(matches) != 1 or matches[0]['size'] != expected_size:
        raise ProbeError('SAVED_ASSET_SIZE_MISMATCH')
    sha = matches[0]['lfs']['sha256']
    if not re.fullmatch(r'[a-f0-9]{64}', sha):
        raise ProbeError('SAVED_ASSET_HASH_INVALID')
    return {'id': repository, 'revision': revision, 'asset': asset, 'size': expected_size,
            'recorded_full_sha256': sha,
            'url': f'https://huggingface.co/{repository}/resolve/{revision}/{asset}'}


def no_duplicate_keys(pairs):
    result = {}
    for key, value in pairs:
        if key in result:
            raise ProbeError('DUPLICATE_JSON_KEY')
        result[key] = value
    return result


def original_header(reader, source):
    header_length = struct.unpack('<Q', reader.read(source, 0, 8, 'original-header-length'))[0]
    if not 2 <= header_length <= 65536:
        raise ProbeError('ORIGINAL_HEADER_LIMIT')
    raw = reader.read(source, 8, header_length, 'original-header')
    header = json.loads(raw, object_pairs_hook=no_duplicate_keys)
    saved = json.loads((EVIDENCE / 'original-safetensors-header.json').read_text())
    if header != saved:
        raise ProbeError('ORIGINAL_HEADER_DIFFERS_FROM_SAVED_IMMUTABLE_METADATA')
    item = header.get(POSITION_KEY)
    if not item or item.get('dtype') != 'F32' or item.get('shape') != [512, 384] or item.get('data_offsets') != [7168, 793600]:
        raise ProbeError('ORIGINAL_POSITION_TENSOR_MISMATCH')
    if 8 + header_length + item['data_offsets'][1] > source['size']:
        raise ProbeError('ORIGINAL_POSITION_OUT_OF_BOUNDS')
    return header_length, header


def gguf_specs(header):
    """Known BERT state-dict mapping; unsupported keys/shapes STOP, never inferred aliases."""
    fixed = {
        'embeddings.LayerNorm.bias': 'token_embd_norm.bias',
        'embeddings.LayerNorm.weight': 'token_embd_norm.weight',
        POSITION_KEY: 'position_embd.weight',
        'embeddings.token_type_embeddings.weight': 'token_types.weight',
        'embeddings.word_embeddings.weight': 'token_embd.weight',
    }
    components = {
        'attention.self.query': 'attn_q', 'attention.self.key': 'attn_k',
        'attention.self.value': 'attn_v', 'attention.output.dense': 'attn_output',
        'attention.output.LayerNorm': 'attn_output_norm', 'intermediate.dense': 'ffn_up',
        'output.dense': 'ffn_down', 'output.LayerNorm': 'layer_output_norm',
    }
    ignored = {'__metadata__', 'embeddings.position_ids', 'pooler.dense.weight', 'pooler.dense.bias'}
    expected = {}
    for name, value in header.items():
        if name in ignored:
            continue
        mapped = fixed.get(name)
        if mapped is None:
            match = re.fullmatch(r'encoder\.layer\.(\d+)\.(.+)\.(weight|bias)', name)
            if not match or not 0 <= int(match[1]) < 12 or match[2] not in components:
                raise ProbeError('UNEXPECTED_ORIGINAL_TENSOR')
            mapped = f'blk.{match[1]}.{components[match[2]]}.{match[3]}'
        if value['dtype'] != 'F32':
            raise ProbeError('UNEXPECTED_ORIGINAL_DTYPE')
        shape = list(value['shape'])
        if name == POSITION_KEY:
            shape[0] -= 1  # Locator hypothesis, validated against converted directory before reads.
        if len(shape) not in (1, 2) or any(type(n) is not int or n <= 0 for n in shape):
            raise ProbeError('UNEXPECTED_ORIGINAL_SHAPE')
        f32 = len(shape) == 1 or name in (POSITION_KEY, 'embeddings.token_type_embeddings.weight')
        expected[mapped] = {'shape': list(reversed(shape)), 'type': 0 if f32 else 1}
    if len(expected) != 197 or sum(item['type'] == 0 for item in expected.values()) != 124:
        raise ProbeError('EXPECTED_TENSOR_INVENTORY_MISMATCH')
    payload = sum(math.prod(item['shape']) * (4 if item['type'] == 0 else 2) for item in expected.values())
    if payload != GGUF_SIZE - DATA_START:
        raise ProbeError('LOCATOR_PAYLOAD_DERIVATION_FAILED')
    return expected


def align(value, n=32):
    return (value + n - 1) // n * n


def parse_directory(window, absolute_start, expected):
    """Require all197 descriptors and the exact aligned data boundary; no partial-name guess."""
    candidates = set()
    for name in expected:
        needle = struct.pack('<Q', len(name.encode())) + name.encode()
        position = window.find(needle)
        while position >= 0:
            candidates.add(position)
            position = window.find(needle, position + 1)
    valid = []
    for start in sorted(candidates):
        cursor = start
        found = {}
        try:
            for _ in range(197):
                length = struct.unpack_from('<Q', window, cursor)[0]
                cursor += 8
                if not 1 <= length <= 128:
                    raise ValueError('name bounds')
                name = window[cursor:cursor + length].decode('utf8')
                cursor += length
                dimensions = struct.unpack_from('<I', window, cursor)[0]
                cursor += 4
                if name in found or name not in expected or dimensions not in (1, 2):
                    raise ValueError('name/dimensions')
                shape = list(struct.unpack_from('<' + 'Q' * dimensions, window, cursor))
                cursor += 8 * dimensions
                dtype, offset = struct.unpack_from('<IQ', window, cursor)
                cursor += 12
                spec = expected[name]
                if shape != spec['shape'] or dtype != spec['type']:
                    raise ValueError('shape/type')
                length_bytes = math.prod(shape) * (4 if dtype == 0 else 2)
                if offset % 32 or offset + length_bytes > GGUF_SIZE - DATA_START:
                    raise ValueError('tensor payload range')
                found[name] = {'shape': shape, 'type': dtype, 'offset': offset, 'bytes': length_bytes}
            if set(found) != set(expected) or align(absolute_start + cursor) != DATA_START:
                raise ValueError('directory end/inventory')
            if any(window[cursor:DATA_START - absolute_start]):
                raise ValueError('nonzero directory padding')
            payload_cursor = 0
            for item in sorted(found.values(), key=lambda item: item['offset']):
                if item['offset'] != align(payload_cursor):
                    raise ValueError('gap/overlap')
                payload_cursor = item['offset'] + item['bytes']
            if align(payload_cursor) != GGUF_SIZE - DATA_START:
                raise ValueError('payload end')
            valid.append({'directory_start': absolute_start + start, 'directory_end': absolute_start + cursor,
                          'data_start': DATA_START, 'tensor_count': len(found), 'f32_count': 124,
                          'f16_count': 73, 'position': found['position_embd.weight']})
        except (ValueError, UnicodeError, struct.error, OverflowError):
            continue
    if len(valid) != 1:
        raise ProbeError('FULL_197_TENSOR_DIRECTORY_NOT_UNIQUELY_VALIDATED_STOP')
    return valid[0]


def compare_rows(original, converted, dtype):
    if dtype not in (0, 1):
        raise ProbeError('POSITION_DTYPE_UNSUPPORTED')
    nbytes = 4 if dtype == 0 else 2
    if len(original) != 5 * 384 * 4 or len(converted) != 4 * 384 * nbytes:
        raise ProbeError('POSITION_ROW_BYTES_MISMATCH')
    original_values = struct.unpack('<' + 'f' * (5 * 384), original)
    converted_values = struct.unpack('<' + ('f' if dtype == 0 else 'e') * (4 * 384), converted)
    if not all(math.isfinite(value) for value in original_values + converted_values):
        raise ProbeError('NONFINITE_POSITION_VALUES')
    records = []
    for row in range(4):
        actual = converted_values[row * 384:(row + 1) * 384]
        comparisons = {}
        for label, index in [('same_row', row), ('shift_plus_one', row + 1)]:
            wanted = original_values[index * 384:(index + 1) * 384]
            if dtype == 1:
                wanted = tuple(struct.unpack('<e', struct.pack('<e', value))[0] for value in wanted)
            differences = [abs(a - b) for a, b in zip(actual, wanted)]
            comparisons[label] = {'matching_values': sum(a == b for a, b in zip(actual, wanted)),
                                  'total_values': 384, 'max_absolute_difference': max(differences)}
        records.append({'converted_row': row, **comparisons})
    shifted = all(row['shift_plus_one']['matching_values'] == 384 for row in records)
    same = all(row['same_row']['matching_values'] == 384 for row in records)
    verdict = ('SHIFT_PLUS_ONE_ROW_MATCH_CONFIRMED' if shifted and not same else
               'SHIFT_HYPOTHESIS_FALSIFIED_SAME_ROWS_MATCH' if same and not shifted else
               'AMBIGUOUS_IDENTICAL_ROWS' if shifted and same else 'NO_EXACT_ROW_PARITY_UNRESOLVED')
    return {'finding': verdict, 'converted_dtype': 'F32' if dtype == 0 else 'F16', 'rows': records,
            'interpretation': 'Tensor-value comparison only. No inference, retrieval improvement or acceptance claim.'}


def run(output, reader=None):
    reader = reader or RangeReader(output)
    original = load_pin('intfloat__multilingual-e5-small.json', 'model.safetensors', ORIGINAL_SIZE)
    converted = load_pin('second-candidate-metadata.json', 'multilingual-e5-small-f16.gguf', GGUF_SIZE)
    length, header = original_header(reader, original)
    expected = gguf_specs(header)
    preamble = reader.read(converted, 0, 24, 'gguf-preamble')
    if struct.unpack('<4sIQQ', preamble) != (b'GGUF', 3, 197, 35):
        raise ProbeError('GGUF_PREAMBLE_MISMATCH')
    directory = parse_directory(reader.read(converted, DATA_START - DIRECTORY_WINDOW, DIRECTORY_WINDOW,
                                           'gguf-directory-window'), DATA_START - DIRECTORY_WINDOW, expected)
    original_rows = reader.read(original, 8 + length + header[POSITION_KEY]['data_offsets'][0], 5 * 384 * 4,
                                'original-position-rows-0-4')
    position = directory['position']
    converted_rows = reader.read(converted, DATA_START + position['offset'], 4 * 384 * (4 if position['type'] == 0 else 2),
                                 'gguf-position-rows-0-3')
    return {'status': 'BOUNDED_COMPARISON_COMPLETED_NOT_MODEL_ACCEPTANCE', 'sources': [original, converted],
            'directory': directory, 'comparison': compare_rows(original_rows, converted_rows, position['type']),
            'body_bytes_received': reader.consumed, 'body_cap': BUDGET, 'full_file_sha_verified': False,
            'model_inference_performed': False, 'scientific_or_semantic_acceptance': False}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--output', default='artifacts/e5-position-range')
    args = parser.parse_args()
    output = pathlib.Path(args.output)
    reader = RangeReader(output)
    code = 0
    try:
        result = run(output, reader)
    except Exception as error:
        # Do not print signed redirect URLs, error response bodies, or whole assets.
        result = {'status': 'BLOCKED_NO_NEW_ACCEPTANCE', 'error_type': type(error).__name__,
                  'reason': str(error) if isinstance(error, ProbeError) else 'UNEXPECTED_PROBE_ERROR_SEE_TYPE',
                  'body_bytes_received': reader.consumed, 'body_cap': BUDGET,
                  'full_file_sha_verified': False, 'model_inference_performed': False,
                  'scientific_or_semantic_acceptance': False}
        code = 1
    finally:
        reader.checkpoint()
    (output / 'result.json').write_text(json.dumps(result, indent=2) + '\n')
    print(json.dumps({key: value for key, value in result.items() if key not in ('sources', 'directory')}, indent=2))
    return code


if __name__ == '__main__':
    raise SystemExit(main())
