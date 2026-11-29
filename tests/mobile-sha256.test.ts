/** Independent Node/phone digest compatibility, not model intelligence acceptance. */
import test from 'node:test';
import assert from 'node:assert/strict';
import {createHash as nodeHash} from 'node:crypto';
import {createHash as phoneHash} from '../mobile/src/shims/crypto.ts';
test('phone SHA256 matches standard vectors and Node for Arabic and byte chunks',()=>{
 assert.equal(phoneHash('sha256').update('abc').digest('hex'),'ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad');
 for(const chunks of [[],['ملخص مرخص',' — شعر وبشرة'],[Uint8Array.from({length:256},(_,i)=>i)],['a','b','c']]){
  const phone=phoneHash('sha256'),node=nodeHash('sha256');for(const chunk of chunks){phone.update(chunk);node.update(chunk);}assert.equal(phone.digest('hex'),node.digest('hex'));
 }
 assert.equal(phoneHash('SHA256').update('abc').digest('base64url'),nodeHash('sha256').update('abc').digest('base64url'));
 assert.deepEqual(new Uint8Array(phoneHash('sha256').update('abc').digest()),new Uint8Array(nodeHash('sha256').update('abc').digest()));
});
test('phone SHA256 rejects unknown algorithms and reuse after digest',()=>{
 assert.throws(()=>phoneHash('sha1'));const h=phoneHash('sha256').update('a');h.digest();assert.throws(()=>h.digest());assert.throws(()=>h.update('b'));
});
