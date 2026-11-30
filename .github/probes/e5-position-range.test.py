#!/usr/bin/env python3
"""Protocol/parser tests only. Network is forbidden and no model inference is performed."""
import importlib.util
import io
import json
import pathlib
import struct
import tempfile
import unittest
import urllib.error
from unittest.mock import patch

PATH = pathlib.Path(__file__).with_name('e5-position-range.py')
spec = importlib.util.spec_from_file_location('e5_probe', PATH)
probe = importlib.util.module_from_spec(spec)
spec.loader.exec_module(probe)


class Response:
    def __init__(self, body, status=206, headers=None):
        self.body = io.BytesIO(body)
        self.status = status
        self.headers = headers or {}
        self.read_calls = 0
        self.closed = False
    def getcode(self): return self.status
    def read(self, n):
        self.read_calls += 1
        return self.body.read(n)
    def close(self): self.closed = True


class Opener:
    def __init__(self, response): self.response = response; self.calls = 0
    def open(self, request, timeout):
        self.calls += 1
        if request.headers.get('Accept-encoding') != 'identity': raise AssertionError('identity request required')
        return self.response


def response(body=b'GGUF', status=206, **headers):
    values = {'Content-Range': f'bytes 0-{len(body)-1}/100', 'Content-Length': str(len(body))}
    values.update(headers)
    return Response(body, status, values)


class Protocol(unittest.TestCase):
    def setUp(self): self.temp = tempfile.TemporaryDirectory(); self.source = {'id': 'fixture', 'url': 'https://example.test/pinned', 'size': 100}
    def tearDown(self): self.temp.cleanup()
    def reader(self, value): return probe.RangeReader(self.temp.name, Opener(value))
    def test_200_rejected_before_reading_body(self):
        value = response(status=200)
        reader = self.reader(value)
        with self.assertRaisesRegex(probe.ProbeError, 'HTTP_200_BODY_NOT_READ'): reader.read(self.source, 0, 4, 'fixture')
        self.assertEqual(value.read_calls, 0); self.assertEqual(reader.consumed, 0); self.assertTrue(value.closed)
    def test_wrong_range_total_length_or_encoding_never_reads_body(self):
        for key, invalid in [('Content-Range', 'bytes 0-3/101'), ('Content-Length', '10000'), ('Content-Encoding', 'gzip'), ('Transfer-Encoding', 'chunked')]:
            with self.subTest(header=key):
                value = response(**{key: invalid}); reader = self.reader(value)
                with self.assertRaises(probe.ProbeError): reader.read(self.source, 0, 4, 'fixture')
                self.assertEqual(value.read_calls, 0); self.assertEqual(reader.consumed, 0)
    def test_exact_fragment_saved_and_budget_exhaustion_blocks_next_request(self):
        value = response(); reader = self.reader(value); reader.consumed = probe.BUDGET - 4
        self.assertEqual(reader.read(self.source, 0, 4, 'fixture'), b'GGUF'); self.assertEqual(reader.consumed, probe.BUDGET)
        self.assertEqual(pathlib.Path(self.temp.name, 'fixture.bin').read_bytes(), b'GGUF')
        with self.assertRaisesRegex(probe.ProbeError, 'BUDGET'): reader.read(self.source, 0, 1, 'extra')
        self.assertEqual(reader.opener.calls, 1)
    def test_short_body_is_explicit_failure(self):
        value = Response(b'GG', headers={'Content-Range': 'bytes 0-3/100', 'Content-Length': '4'})
        reader = self.reader(value)
        with self.assertRaisesRegex(probe.ProbeError, 'SHORT_RANGE_BODY'): reader.read(self.source, 0, 4, 'fixture')
        self.assertEqual(reader.consumed, 2)
    def test_redirect_body_is_not_consumed_and_https_required(self):
        class RedirectBody(io.BytesIO):
            def read(self, *args): raise AssertionError('redirect body must never be read')
        class RedirectOpener:
            def open(self, request, timeout):
                raise urllib.error.HTTPError(request.full_url, 302, 'redirect', {'Location': 'http://example.test/unsafe'}, RedirectBody(b'forbidden'))
        reader = probe.RangeReader(self.temp.name, RedirectOpener())
        with self.assertRaisesRegex(probe.ProbeError, 'HTTPS_ONLY'): reader.read(self.source, 0, 4, 'fixture')
        self.assertEqual(reader.consumed, 0)


def fixture_directory():
    original = json.loads((probe.EVIDENCE / 'original-safetensors-header.json').read_text())
    expected = probe.gguf_specs(original)
    entries = bytearray(); offset = 0; descriptor_offsets = {}
    for name, item in expected.items():
        descriptor_offsets[name] = len(entries)
        encoded = name.encode(); entries.extend(struct.pack('<Q', len(encoded)) + encoded)
        entries.extend(struct.pack('<I', len(item['shape'])) + struct.pack('<' + 'Q' * len(item['shape']), *item['shape']))
        entries.extend(struct.pack('<IQ', item['type'], offset))
        offset = probe.align(offset + probe.math.prod(item['shape']) * (4 if item['type'] == 0 else 2))
    padding = (-len(entries)) % 32
    prefix = probe.DIRECTORY_WINDOW - len(entries) - padding
    return b'\xff' * prefix + entries + b'\0' * padding, expected, prefix, descriptor_offsets


class Directory(unittest.TestCase):
    def test_all197_real_saved_tensor_shapes_and_offsets_required(self):
        window, expected, _, _ = fixture_directory()
        parsed = probe.parse_directory(window, probe.DATA_START - len(window), expected)
        self.assertEqual(parsed['tensor_count'], 197); self.assertEqual(parsed['position']['shape'], [384, 511]); self.assertEqual(parsed['data_start'], 6833600)
    def test_single_tensor_name_shape_type_and_offset_corruption_each_stops(self):
        window, expected, prefix, positions = fixture_directory()
        name = 'position_embd.weight'; at = prefix + positions[name]; name_bytes = len(name.encode())
        points = [at + 8, at + 8 + name_bytes + 4, at + 8 + name_bytes + 4 + 16, at + 8 + name_bytes + 4 + 16 + 4]
        for point in points:
            with self.subTest(offset=point):
                corrupt = bytearray(window); corrupt[point] ^= 1
                with self.assertRaisesRegex(probe.ProbeError, 'FULL_197'): probe.parse_directory(bytes(corrupt), probe.DATA_START - len(window), expected)
    def test_wrong_boundary_or_nonzero_padding_is_not_extended_or_guessed(self):
        window, expected, _, _ = fixture_directory()
        with self.assertRaisesRegex(probe.ProbeError, 'FULL_197'): probe.parse_directory(window, probe.DATA_START - len(window) + 32, expected)
    def test_unknown_original_tensor_rejected(self):
        header = json.loads((probe.EVIDENCE / 'original-safetensors-header.json').read_text()); header['unregistered.weight'] = {'dtype': 'F32', 'shape': [1]}
        with self.assertRaisesRegex(probe.ProbeError, 'UNEXPECTED_ORIGINAL'): probe.gguf_specs(header)


class Rows(unittest.TestCase):
    def fixture(self): return struct.pack('<' + 'f' * (5 * 384), *[row + col / 4096 for row in range(5) for col in range(384)])
    def test_shifted_and_unchanged_rows_distinguished_over_every_value(self):
        original = self.fixture()
        self.assertEqual(probe.compare_rows(original, original[1536:], 0)['finding'], 'SHIFT_PLUS_ONE_ROW_MATCH_CONFIRMED')
        self.assertEqual(probe.compare_rows(original, original[:4*1536], 0)['finding'], 'SHIFT_HYPOTHESIS_FALSIFIED_SAME_ROWS_MATCH')
    def test_f16_rounding_supported_without_f32_bitwise_assumption(self):
        original = self.fixture(); values = struct.unpack('<' + 'f' * (4 * 384), original[1536:])
        converted = struct.pack('<' + 'e' * len(values), *values)
        self.assertEqual(probe.compare_rows(original, converted, 1)['finding'], 'SHIFT_PLUS_ONE_ROW_MATCH_CONFIRMED')
    def test_one_changed_value_cannot_be_counted_as_exact_shift(self):
        original = self.fixture(); changed = bytearray(original[1536:]); struct.pack_into('<f', changed, 23*4, 123.0)
        result = probe.compare_rows(original, bytes(changed), 0)
        self.assertEqual(result['finding'], 'NO_EXACT_ROW_PARITY_UNRESOLVED'); self.assertEqual(result['rows'][0]['shift_plus_one']['matching_values'], 383)


if __name__ == '__main__':
    # Any accidental default networking in tests fails immediately.
    with patch.object(urllib.request.OpenerDirector, 'open', side_effect=AssertionError('NETWORK_FORBIDDEN_IN_UNIT_TESTS')):
        unittest.main(verbosity=2)
