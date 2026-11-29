// node:crypto subset used by server/src/security.ts and config.ts, implemented with audited pure-JS primitives (@noble/hashes)
// and WebCrypto randomness. scrypt parameters equal Node's scryptSync defaults (N=16384, r=8, p=1) so password hashes are
// byte-compatible between the server and the phone (a backup restored on another device keeps working logins).
import { Buffer } from 'buffer';
import { scrypt } from '@noble/hashes/scrypt.js';
import { hmac } from '@noble/hashes/hmac.js';
import { sha256 } from '@noble/hashes/sha2.js';

const bytes = (v: string | Uint8Array) => (typeof v === 'string' ? new TextEncoder().encode(v) : v);
export function randomBytes(n: number): Buffer { const b = new Uint8Array(n); crypto.getRandomValues(b); return Buffer.from(b); }
export function scryptSync(password: string | Uint8Array, salt: Uint8Array, keylen: number): Buffer {
  return Buffer.from(scrypt(bytes(password), salt, { N: 16384, r: 8, p: 1, dkLen: keylen }));
}
export function createHmac(alg: string, key: string | Uint8Array) {
  if (alg !== 'sha256') throw new Error('only sha256 is supported');
  const parts: Uint8Array[] = [];
  const api = {
    update(d: string | Uint8Array) { parts.push(bytes(d)); return api; },
    digest(enc?: 'base64url' | 'hex') {
      const all = new Uint8Array(parts.reduce((n, p) => n + p.length, 0)); let o = 0; for (const p of parts) { all.set(p, o); o += p.length; }
      const out = Buffer.from(hmac(sha256, bytes(key), all));
      return (enc ? out.toString(enc) : out) as never;
    },
  };
  return api;
}
/** Streaming SHA-256 for source-text/cache integrity; byte-compatible with Node. */
class SHA256Hash {
  private readonly state = sha256.create();
  private finished = false;
  update(data: string | Uint8Array): this {
    if (this.finished) throw new Error('Hash already finalized');
    this.state.update(bytes(data));
    return this;
  }
  digest(): Buffer;
  digest(encoding: 'hex' | 'base64url'): string;
  digest(encoding?: 'hex' | 'base64url'): Buffer | string {
    if (this.finished) throw new Error('Hash already finalized');
    this.finished = true;
    const result = Buffer.from(this.state.digest());
    return encoding ? result.toString(encoding) : result;
  }
}
export function createHash(algorithm: string): SHA256Hash {
  if (algorithm.toLowerCase() !== 'sha256') throw new Error('only sha256 is supported');
  return new SHA256Hash();
}
export function timingSafeEqual(a: Uint8Array, b: Uint8Array): boolean {
  if (a.length !== b.length) throw new RangeError('Input buffers must have the same byte length');
  let d = 0; for (let i = 0; i < a.length; i++) d |= a[i]! ^ b[i]!; return d === 0;
}
export default { randomBytes, scryptSync, createHmac, createHash, timingSafeEqual };
