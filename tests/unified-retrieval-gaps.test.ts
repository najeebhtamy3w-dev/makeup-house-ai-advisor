/** Actual unified tools/SQLite; gap telemetry is not semantic sufficiency or model acceptance. */
import test from 'node:test';import assert from 'node:assert/strict';
import {openDb} from '../server/src/db.ts';import {seedKnowledge} from '../server/src/cp07/store.ts';
import {Plan,ToolCall,EMPTY_MEMORY} from '../server/src/intelligence/contracts.ts';import {executeTool} from '../server/src/intelligence/tools.ts';
const fresh=()=>{const db=openDb(':memory:');seedKnowledge(db);return db;};
const gaps=(db:ReturnType<typeof fresh>)=>db.prepare('SELECT gap_key,hits,status,label_ar FROM knowledge_gaps ORDER BY gap_key').all() as {gap_key:string;hits:number;status:string;label_ar:string}[];
test('actual empty unified retrieval logs a canonical ingredient once per invocation and deduplicates aliases',()=>{const db=fresh();try{
 const plan=Plan.parse({intent:'ingredient',ingredients:['Glycerine','glycerol','جليسرين']});const call=ToolCall.parse({name:'retrieve_scientific_evidence',query:'zz_no_matching_scientific_tokens_zz'});
 assert.equal(executeTool(db,call,plan,EMPTY_MEMORY,'private input').facts.length,0);assert.deepEqual(gaps(db).map(g=>[g.gap_key,g.hits]),[['ingredient:glycerin',1]]);
 executeTool(db,call,plan,EMPTY_MEMORY,'another input');assert.deepEqual(gaps(db).map(g=>[g.gap_key,g.hits]),[['ingredient:glycerin',2]]);
}finally{db.close();}});
test('empty evidence recording uses canonical bounded concepts, never query/user/memory/private ingredient prose',()=>{const db=fresh();try{
 const secret='اسمي نجيب privacy.person@example.test +967777123456';const plan=Plan.parse({intent:'consultation',skin:['normal'],hair:['normal'],concerns:['unknown'],ingredients:[secret,'glycerin '+secret],queries:[secret],question:secret});
 const oldFetch=globalThis.fetch;let network=0;try{globalThis.fetch=(()=>{network++;throw Error('NO_NETWORK');})as typeof fetch;const r=executeTool(db,ToolCall.parse({name:'retrieve_scientific_evidence',query:secret}),plan,{...EMPTY_MEMORY,ingredients:[secret]},secret);assert.equal(r.facts.length,0);assert.deepEqual(gaps(db).map(g=>g.gap_key),['subject:scientific_evidence']);assert.equal(network,0);}finally{globalThis.fetch=oldFetch;}
 const stored=JSON.stringify(gaps(db));assert.ok(!stored.includes('privacy.person'));assert.ok(!stored.includes('777123456'));assert.ok(!stored.includes('نجيب'));assert.equal((db.prepare('SELECT count(*) n FROM knowledge_ingestion_jobs').get()as{n:number}).n,0);
}finally{db.close();}});

test('nonempty retrieval does not log a gap or promote unreviewed retrieved claims',()=>{const db=fresh();try{
 const before=db.prepare('SELECT * FROM knowledge_claims ORDER BY id').all();const r=executeTool(db,ToolCall.parse({name:'retrieve_scientific_evidence',query:'glycerin'}),Plan.parse({intent:'ingredient',ingredients:['glycerin']}),EMPTY_MEMORY,'');assert.ok(r.facts.length>0);assert.ok(r.facts.some(f=>f.review_level==='none'));assert.deepEqual(gaps(db),[]);assert.deepEqual(db.prepare('SELECT * FROM knowledge_claims ORDER BY id').all(),before);
}finally{db.close();}});
test('covered and dismissed gaps retain their state; reviewed knowledge stays unchanged',()=>{const db=fresh();try{
 const row=db.prepare('SELECT id FROM knowledge_claims ORDER BY id LIMIT 1').get()as{id:string};db.prepare("UPDATE knowledge_claims SET state='approved',review_level='qualified_scientific',text_ar='Reviewed fixture text' WHERE id=?").run(row.id);const before=db.prepare('SELECT * FROM knowledge_claims ORDER BY id').all();
 const call=ToolCall.parse({name:'retrieve_scientific_evidence',query:'zz_noscience_zz'}),plan=Plan.parse({intent:'ingredient',ingredients:['nicotinamide','niacinamide']});executeTool(db,call,plan,EMPTY_MEMORY,'');db.prepare("UPDATE knowledge_gaps SET status='covered'").run();executeTool(db,call,plan,EMPTY_MEMORY,'');assert.equal(gaps(db)[0].status,'covered');assert.equal(gaps(db)[0].hits,2);db.prepare("UPDATE knowledge_gaps SET status='dismissed'").run();executeTool(db,call,plan,EMPTY_MEMORY,'');assert.equal(gaps(db)[0].status,'dismissed');assert.equal(gaps(db)[0].hits,3);assert.equal(gaps(db).length,1);assert.deepEqual(db.prepare('SELECT * FROM knowledge_claims ORDER BY id').all(),before);
}finally{db.close();}});
test('one invocation records at most six finite canonical concepts and no raw plan fragments',()=>{const db=fresh();try{
 const plan=Plan.parse({intent:'ingredient',skin:['dry','oily'],hair:['damaged'],concerns:['acne','dandruff','sensitivity'],ingredients:['glycerin','urea','petrolatum','niacinamide','panthenol','dimethicone','retinol','adapalene']});const r=executeTool(db,ToolCall.parse({name:'retrieve_scientific_evidence',query:'zz_noscience_zz'}),plan,EMPTY_MEMORY,'');assert.equal(r.facts.length,0);assert.equal(gaps(db).length,6);assert.ok(gaps(db).every(g=>/^(ingredient|subject):[a-z0-9 ._-]+$/.test(g.gap_key)&&g.hits===1));
}finally{db.close();}});
test('empty catalogue/context/image results and audits without retrieval never manufacture scientific gaps',()=>{const db=fresh();try{
 const plan=Plan.parse({intent:'consultation',hair:['dry']});for(const name of ['get_system_capabilities','retrieve_conversation_context','search_local_products','search_global_products','get_product_images','scientific_specialist'])executeTool(db,ToolCall.parse({name,query:'zz_noscience_zz',...(name==='scientific_specialist'?{specialist:'evidence'}:{})}),plan,EMPTY_MEMORY,'');assert.deepEqual(gaps(db),[]);
}finally{db.close();}});
test('actual empty specialist, ingredient-compatibility and routine retrievals share safe gap telemetry only',()=>{const db=fresh();try{
 db.prepare("UPDATE knowledge_claims SET state='rejected'").run();const before=db.prepare('SELECT * FROM knowledge_claims ORDER BY id').all();const plan=Plan.parse({intent:'routine',hair:['dry'],concerns:['breakage']});for(const call of [{name:'scientific_specialist',specialist:'hair'},{name:'analyze_ingredient_compatibility'},{name:'build_cosmetic_routine'}])assert.equal(executeTool(db,ToolCall.parse({...call,query:'zz_noscience_zz'}),plan,EMPTY_MEMORY,'').facts.length,0);
 assert.deepEqual(gaps(db).map(g=>[g.gap_key,g.hits]),[['subject:dry hair',3],['subject:hair breakage',3]]);assert.deepEqual(db.prepare('SELECT * FROM knowledge_claims ORDER BY id').all(),before);assert.equal((db.prepare('SELECT count(*) n FROM knowledge_ingestion_jobs').get()as{n:number}).n,0);
}finally{db.close();}});
