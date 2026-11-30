import test from 'node:test';
import assert from 'node:assert/strict';
import {openDb,type DB} from '../server/src/db.ts';
import {retrieveKnowledgeGraph} from '../server/src/intelligence/knowledge-links.ts';
import {registerSemanticEncoder,SEMANTIC_BOUNDS,type SemanticEncoder} from '../server/src/intelligence/semantic-retrieval.ts';

// Unit basis vectors exercise the contract ONLY; they are not E5/model-quality evidence.
const unit=(at:number)=>Array.from({length:384},(_,i)=>i===at?1:0);
function fresh(){const db=openDb(':memory:');db.exec(`
 INSERT INTO knowledge_topics(id,domain,title_ar) VALUES ('synthetic','general','Synthetic fixtures, not science');
 INSERT INTO knowledge_sources(id,title,url,publisher,source_type,evidence_level,license_status,accessed_at,origin,created_at)
 VALUES ('fixture','Synthetic test source','https://example.invalid/fixture','Test','other','unknown','unknown','2026-01-01','manual','2026-01-01');
 `);return db;}
function claim(db:DB,id:string,text:string,state='approved',origin='manual',linked=true){
 db.prepare("INSERT INTO knowledge_claims(id,topic_id,kind,text_ar,state,origin,created_at,updated_at) VALUES (?,'synthetic','education',?,?,?,'2026-01-01','2026-01-01')").run(id,text,state,origin);
 if(linked)db.prepare("INSERT INTO knowledge_claim_sources(claim_id,source_id) VALUES (?,'fixture')").run(id);
}
function fixtureEncoder(calls:{kind:string;texts:string[]}[]):SemanticEncoder{return{id:'TEST_SYNTHETIC_BASIS_NOT_E5',dimensions:384,encode(texts,kind){calls.push({kind,texts:[...texts]});return texts.map(text=>unit(text==='alpha'?0:1));}};}

test('semantic vectors in request data cannot activate neural retrieval; unregistered results stay lexical',()=>{
 const db=fresh();try{claim(db,'a','alpha');const result=retrieveKnowledgeGraph(db,{query:'opaque',semantic_vectors:[unit(0)]} as any);
 assert.equal(result.claims.length,0);assert.equal(result.retrieval.semantic_embeddings,false);assert.equal(result.retrieval.semantic.status,'not_registered');assert.equal(result.retrieval.method,'hybrid_alias_structured_bm25_rrf');
 }finally{db.close();}
});
test('internal encoder adds a ranking without elevating review/source authority or changing claims',()=>{
 const db=fresh();try{claim(db,'a','alpha');claim(db,'b','beta','pending_review','curated_seed');const calls:{kind:string;texts:string[]}[]=[];const before=db.prepare('SELECT total_changes() n').get()!.n;
 registerSemanticEncoder(db,fixtureEncoder(calls));const result=retrieveKnowledgeGraph(db,{query:'opaque'});
 assert.equal(result.claims[0].id,'b');assert.equal(result.retrieval.semantic_embeddings,true);assert.equal(result.retrieval.ranking_lists,1);assert.equal(result.claims[0].state,'pending_review');assert.equal(result.claims[0].review_level,'none');assert.equal(result.claims[0].sources[0].id,'fixture');assert.equal(db.prepare('SELECT total_changes() n').get()!.n,before);
 assert.deepEqual(calls.map(c=>[c.kind,c.texts.length]),[['passage',2],['query',1]]);
 }finally{db.close();}
});
test('current authority and linked source eligibility override cached semantic matches',()=>{
 const db=fresh();try{claim(db,'a','alpha');claim(db,'b','beta');claim(db,'manual-pending','beta','pending_review');claim(db,'rejected','beta','rejected');claim(db,'superseded','beta','superseded');claim(db,'unlinked','beta','approved','manual',false);
 const calls:{kind:string;texts:string[]}[]=[];registerSemanticEncoder(db,fixtureEncoder(calls));assert.equal(retrieveKnowledgeGraph(db,{query:'opaque'}).claims[0].id,'b');
 db.prepare("UPDATE knowledge_claims SET state='rejected' WHERE id='b'").run();db.prepare("DELETE FROM knowledge_claim_sources WHERE claim_id='a'").run();const result=retrieveKnowledgeGraph(db,{query:'opaque'});
 assert.equal(result.claims.length,0);assert.equal(result.retrieval.semantic.status,'empty_corpus');assert.equal(calls.length,2);assert.deepEqual(calls[0].texts,['alpha','beta']);
 }finally{db.close();}
});
test('same-id text edit invalidates cached vectors even without timestamp/version changes',()=>{
 const db=fresh();try{claim(db,'a','alpha');claim(db,'b','beta');const calls:{kind:string;texts:string[]}[]=[];registerSemanticEncoder(db,fixtureEncoder(calls));retrieveKnowledgeGraph(db,{query:'opaque'});retrieveKnowledgeGraph(db,{query:'opaque'});
 assert.equal(calls.filter(c=>c.kind==='passage').length,1);db.prepare("UPDATE knowledge_claims SET text_ar='changed alpha' WHERE id='a'").run();const result=retrieveKnowledgeGraph(db,{query:'opaque'});
 assert.deepEqual(calls.filter(c=>c.kind==='passage').map(c=>c.texts),[['alpha','beta'],['changed alpha']]);assert.equal(result.retrieval.semantic.cache_hits,1);assert.equal(result.retrieval.semantic.scores[0].id,'a');
 }finally{db.close();}
});
test('zero, nonfinite, wrong-dimension and unnormalized vectors fall back to identical lexical results',()=>{
 for(const bad of [Array(384).fill(0),[...unit(0).slice(0,383)],unit(0).map((v,i)=>i===2?NaN:v),unit(0).map((v,i)=>i===2?Infinity:v),unit(0).map(v=>v*2)]){
  const db=fresh();try{claim(db,'a','alpha');const baseline=retrieveKnowledgeGraph(db,{query:'alpha'});registerSemanticEncoder(db,{id:'INVALID_TEST_BACKEND',dimensions:384,encode:texts=>texts.map(()=>bad)});const result=retrieveKnowledgeGraph(db,{query:'alpha'});
   assert.equal(result.retrieval.semantic.status,'invalid_output');assert.equal(result.retrieval.semantic_embeddings,false);assert.deepEqual(result.claims,baseline.claims);assert.equal(result.retrieval.method,baseline.retrieval.method);
  }finally{db.close();}
 }
});
test('encoder exceptions and invalid query vector never expose stale/new neural rankings or raw failure text',()=>{
 const db=fresh();try{claim(db,'a','alpha');const baseline=retrieveKnowledgeGraph(db,{query:'alpha'});registerSemanticEncoder(db,{id:'FAILING_TEST_BACKEND',dimensions:384,encode(){throw new Error('private untrusted backend detail');}});const result=retrieveKnowledgeGraph(db,{query:'alpha'});
 assert.equal(result.retrieval.semantic.status,'encoder_failed');assert.deepEqual(result.claims,baseline.claims);assert.ok(!JSON.stringify(result).includes('private untrusted'));
 registerSemanticEncoder(db,{id:'BAD_QUERY_TEST_BACKEND',dimensions:384,encode:(texts,kind)=>texts.map(()=>kind==='query'?Array(384).fill(0):unit(0))});assert.equal(retrieveKnowledgeGraph(db,{query:'alpha'}).retrieval.semantic.status,'invalid_output');
 }finally{db.close();}
});
test('corpus, text, result lists and encode calls are bounded; blank query invokes no encoder',()=>{
 const db=fresh();try{for(let i=0;i<70;i++)claim(db,String(i).padStart(3,'0'),'beta '.repeat(500));const calls:{kind:string;texts:string[]}[]=[];registerSemanticEncoder(db,fixtureEncoder(calls));assert.equal(retrieveKnowledgeGraph(db,{}).retrieval.semantic.status,'empty_query');assert.equal(calls.length,0);
 const result=retrieveKnowledgeGraph(db,{query:'opaque'});assert.equal(result.retrieval.semantic.corpus_truncated,true);assert.equal(result.retrieval.semantic.corpus_size,64);assert.equal(calls[0].texts.length,64);assert.ok(calls[0].texts.every(t=>t.length<=SEMANTIC_BOUNDS.text_chars));assert.equal(calls[1].texts.length,1);assert.equal(result.retrieval.semantic.ids.length,12);assert.ok(result.claims.length<=6);
 }finally{db.close();}
});
test('registration is DB scoped, replacement clears cached vectors and stale cleanup cannot unregister its replacement',()=>{
 const db=fresh(),other=fresh();try{claim(db,'a','alpha');claim(other,'a','alpha');const calls:{kind:string;texts:string[]}[]=[];const stop=registerSemanticEncoder(db,fixtureEncoder(calls));retrieveKnowledgeGraph(db,{query:'opaque'});assert.equal(retrieveKnowledgeGraph(other,{query:'opaque'}).retrieval.semantic.status,'not_registered');
 const stopNew=registerSemanticEncoder(db,fixtureEncoder(calls));stop();retrieveKnowledgeGraph(db,{query:'opaque'});assert.equal(calls.filter(c=>c.kind==='passage').length,2);stopNew();assert.equal(retrieveKnowledgeGraph(db,{query:'opaque'}).retrieval.semantic.status,'not_registered');
 assert.throws(()=>registerSemanticEncoder(db,{id:'bad',dimensions:12,encode:()=>[]} as any));
 }finally{db.close();other.close();}
});
