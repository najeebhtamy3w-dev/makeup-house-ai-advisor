"""Emit a synthetic EAN-13 test card as a PNG for the Android emulator camera."""
import struct
import sys
import zlib

code = "4006381333931"
assert (sum(int(d) * (3 if i % 2 else 1) for i, d in enumerate(code))) % 10 == 0
left = ["0001101", "0011001", "0010011", "0111101", "0100011",
        "0110001", "0101111", "0111011", "0110111", "0001011"]
parity = ["LLLLLL", "LLGLGG", "LLGGLG", "LLGGGL", "LGLLGG",
          "LGGLLG", "LGGGLL", "LGLGLG", "LGLGGL", "LGGLGL"]
r = [s.translate(str.maketrans("01", "10")) for s in left]
g = [s[::-1] for s in r]
left_bits = "".join((left if k == "L" else g)[int(d)]
                    for k, d in zip(parity[int(code[0])], code[1:7]))
bits = "101" + left_bits + "01010" + "".join(r[int(d)] for d in code[7:]) + "101"
width, height, unit, bar_height = 1280, 720, 3, 150
# The API 35 emulator's imagefile scene projects the texture right of center.
# Place the card at the corresponding optical center so both quiet margins are visible.
start, top = width // 3 - len(bits) * unit // 2, (height - bar_height) // 2
band = b"\xff" * start + b"".join((b"\x00" if bit == "1" else b"\xff") * unit for bit in bits)
band += b"\xff" * (width - len(band))
rgb_band = b"".join(bytes([v]) * 3 for v in band)
raw = b"".join(b"\x00" + (rgb_band if top <= y < top + bar_height else b"\xff" * (3 * width))
               for y in range(height))
def chunk(kind, payload):
    return struct.pack(">I", len(payload)) + kind + payload + struct.pack(">I", zlib.crc32(kind + payload))
with open(sys.argv[1], "wb") as f:
    f.write(b"\x89PNG\r\n\x1a\n")
    f.write(chunk(b"IHDR", struct.pack(">IIBBBBB", width, height, 8, 2, 0, 0, 0)))
    f.write(chunk(b"IDAT", zlib.compress(raw)))
    f.write(chunk(b"IEND", b""))
