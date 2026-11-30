/** Optional internal neural ranking. Registration is trusted code, never request data.
 * Vectors rank already usable records; they cannot create claims or change authority. */
import type {DB} from '../db.ts';
import {USABLE_SQL} from '../cp07/store.ts';

export const SEMANTIC_BOUNDS=Object.freeze({dimensions:384,corpus:64,text_chars:1024,ranking:12,new_passages_per_call:64,queries_per_call:1,norm_tolerance:1e-4});
export interface SemanticEncoder {readonly id:string;readonly dimensions:384;encode(texts:readonly string[],kind:'query'|'passage'):readonly (readonly number[])[]}
interface Cached {text:string;vector:number[]}
interface Registered {encoder:SemanticEncoder;cache:Map<string,Cached>}
const encoders=new WeakMap<DB,Registered>();
export interface SemanticRanking {
 ids:string[];status:'not_registered'|'empty_query'|'empty_corpus'|'active'|'encoder_failed'|'invalid_output';
 encoder_id?:string;corpus_size:number;corpus_truncated:boolean;encoded_passages:number;encoded_queries:number;cache_hits:number;
 scores:{id:string;cosine:number}[];
}

/** No HTTP/IPC route registers an encoder. The installer must verify model/runtime
 * identity first. A new registration drops all old vectors, even with the same id. */
export function registerSemanticEncoder(db:DB,encoder:SemanticEncoder):()=>void{
 if(encoder.dimensions!==384||typeof encoder.id!=='string'||!encoder.id.trim()||encoder.id.length>160||typeof encoder.encode!=='function')throw new Error('INVALID_INTERNAL_SEMANTIC_ENCODER');
 const registered:Registered={encoder,cache:new Map()};encoders.set(db,registered);
 return()=>{if(encoders.get(db)===registered)encoders.delete(db);};
}

class InvalidOutput extends Error{}
function vectors(raw:readonly (readonly number[])[],expected:number):number[][]{
 if(!Array.isArray(raw)||raw.length!==expected)throw new InvalidOutput();
 return raw.map(vector=>{
  if(!Array.isArray(vector)||vector.length!==384||vector.some(value=>typeof value!=='number'||!Number.isFinite(value)))throw new InvalidOutput();
  const norm=Math.sqrt(vector.reduce((sum,value)=>sum+value*value,0));
  if(!Number.isFinite(norm)||norm===0||Math.abs(norm-1)>SEMANTIC_BOUNDS.norm_tolerance)throw new InvalidOutput();
  return [...vector];
 });
}

export function rankSemanticClaims(db:DB,query:string):SemanticRanking{
 const result:SemanticRanking={ids:[],status:'not_registered',corpus_size:0,corpus_truncated:false,encoded_passages:0,encoded_queries:0,cache_hits:0,scores:[]};
 const registered=encoders.get(db);if(!registered)return result;
 result.encoder_id=registered.encoder.id;
 const question=query.trim().slice(0,SEMANTIC_BOUNDS.text_chars);
 if(!question){result.status='empty_query';return result;}
 // Apply current authority and provenance on EVERY call, including cache hits.
 // Never let cached vectors revive rejected/superseded/manual-pending records.
 const rows=db.prepare(`SELECT id,text_ar FROM knowledge_claims WHERE ${USABLE_SQL} AND EXISTS (SELECT 1 FROM knowledge_claim_sources WHERE claim_id=knowledge_claims.id) ORDER BY id LIMIT ?`).all(SEMANTIC_BOUNDS.corpus+1) as {id:string;text_ar:string}[];
 result.corpus_truncated=rows.length>SEMANTIC_BOUNDS.corpus;
 const corpus=rows.slice(0,SEMANTIC_BOUNDS.corpus);result.corpus_size=corpus.length;
 const current=new Set(corpus.map(row=>row.id));for(const id of registered.cache.keys())if(!current.has(id))registered.cache.delete(id);
 if(!corpus.length){result.status='empty_corpus';return result;}
 const changed=corpus.filter(row=>registered.cache.get(row.id)?.text!==row.text_ar);
 result.cache_hits=corpus.length-changed.length;
 try{
  const pending=new Map<string,Cached>();
  if(changed.length){
   result.encoded_passages=changed.length;
   const encoded=vectors(registered.encoder.encode(changed.map(row=>row.text_ar.slice(0,SEMANTIC_BOUNDS.text_chars)),'passage'),changed.length);
   changed.forEach((row,i)=>pending.set(row.id,{text:row.text_ar,vector:encoded[i]}));
  }
  result.encoded_queries=1;
  const questionVector=vectors(registered.encoder.encode([question],'query'),1)[0];
  const scored=corpus.map(row=>{
   const vector=(pending.get(row.id)??registered.cache.get(row.id))!.vector;
   return{id:row.id,cosine:vector.reduce((sum,value,i)=>sum+value*questionVector[i],0)};
  }).filter(row=>row.cosine>0).sort((a,b)=>b.cosine-a.cosine||a.id.localeCompare(b.id)).slice(0,SEMANTIC_BOUNDS.ranking);
  // Commit only a completely validated batch; failure never falls back to stale vectors.
  for(const[id,value]of pending)registered.cache.set(id,value);
  result.status='active';result.scores=scored;result.ids=scored.map(row=>row.id);return result;
 }catch(error){result.status=error instanceof InvalidOutput?'invalid_output':'encoder_failed';return result;}
}
