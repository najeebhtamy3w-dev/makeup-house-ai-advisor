/** Actual Host E5 -> existing graph/RRF integration using synthetic evidence only.
 * One native process/batched documents+queries, no downloads, no catalogue/user data. */
import {createHash} from 'node:crypto';
import {createReadStream,readFileSync,mkdirSync,writeFileSync,existsSync} from 'node:fs';
import {resolve} from 'node:path';
import {spawnSync} from 'node:child_process';
import {openDb} from '../server/src/db.ts';
import {retrieveKnowledgeGraph} from '../server/src/intelligence/knowledge-links.ts';
import {registerSemanticEncoder} from '../server/src/intelligence/semantic-retrieval.ts';

const binary=process.env.MH_E5_BINARY,model=process.env.MH_E5_MODEL,expected=process.env.MH_E5_MODEL_SHA256;
const evidence=process.env.MH_E5_EVIDENCE_DIR;
if(!expected||!/^[a-f0-9]{64}$/.test(expected)||(!evidence&&(!binary||!model)))throw new Error('EXPLICIT_CORRECTED_E5_MODEL_IDENTITY_AND_RUNTIME_OR_EVIDENCE_REQUIRED');
const output=resolve(process.env.MH_E5_RAG_OUT??'artifacts/e5-rag-integration');
if(existsSync(resolve(output,'result.json'))||existsSync(resolve(output,'native-stdout.jsonl')))throw new Error('REFUSE_OVERWRITE_REAL_INFERENCE_EVIDENCE');
mkdirSync(output,{recursive:true});
let actual=expected;
if(!evidence){const digest=createHash('sha256');for await(const chunk of createReadStream(model!))digest.update(chunk);actual=digest.digest('hex');if(actual!==expected)throw new Error('CORRECTED_MODEL_SHA256_MISMATCH');}
const cases=JSON.parse(readFileSync('.github/probes/e5-recovery-cases.json','utf8')) as {documents:{id:string;text:string}[];queries:{id:string;text:string;expected:string;language:string}[]};
if(cases.documents.length>64||cases.queries.length>64)throw new Error('NATIVE_BATCH_LIMIT');
writeFileSync(resolve(output,'cases-before-run.json'),JSON.stringify(cases,null,2)+'\n');
const requests=[{texts:cases.documents.map(d=>d.text),query:false},{texts:cases.queries.map(q=>q.text),query:true}];
writeFileSync(resolve(output,'native-requests.jsonl'),requests.map(r=>JSON.stringify(r)).join('\n')+'\n');
let native:{stdout:string;stderr:string;status:number|null;error?:unknown};
if(evidence){
 const metadata=JSON.parse(readFileSync(resolve(evidence,'conversion.json'),'utf8'));
 const parity=JSON.parse(readFileSync(resolve(evidence,'result.json'),'utf8'));
 const reference=JSON.parse(readFileSync(resolve(evidence,'reference.json'),'utf8'));
 const raw=readFileSync(resolve(evidence,'native-stdout.jsonl'),'utf8');
 const rawHash=createHash('sha256').update(raw).digest('hex');
 if(metadata.sha256!==expected||!parity.reference_parity_pass||!parity.position_tensor_exact||reference.texts.join('\n')!==[...requests[0].texts.map(t=>'passage: '+t),...requests[1].texts.map(t=>'query: '+t)].join('\n')||rawHash!==process.env.MH_E5_VECTORS_SHA256)throw new Error('SAVED_ACTUAL_VECTOR_EVIDENCE_MISMATCH');
 native={stdout:raw,stderr:readFileSync(resolve(evidence,'native-stderr.log'),'utf8'),status:0};
 writeFileSync(resolve(output,'inference-evidence.json'),JSON.stringify({mode:'REUSED_ACTUAL_NATIVE_OUTPUT_NO_REDUNDANT_INFERENCE',original_source:parity.source_commit,raw_sha256:rawHash,reference_parity_pass:true},null,2)+'\n');
}else native=spawnSync(binary!,[model!],{input:requests.map(r=>JSON.stringify(r)).join('\n')+'\n',encoding:'utf8',timeout:180_000,maxBuffer:8*1024*1024});
writeFileSync(resolve(output,'native-stdout.jsonl'),native.stdout??'');writeFileSync(resolve(output,'native-stderr.log'),native.stderr??'');
if(native.error||native.status!==0)throw new Error('ACTUAL_E5_NATIVE_INFERENCE_FAILED');
const responses=(native.stdout??'').trim().split('\n').map(line=>JSON.parse(line));
if(responses.length!==2||responses.some((r,i)=>!Array.isArray(r.vectors)||r.vectors.length!==requests[i].texts.length))throw new Error('NATIVE_VECTOR_BATCH_PROTOCOL');
const passageVectors=new Map(cases.documents.map((d,i)=>[d.text,responses[0].vectors[i] as number[]]));
const queryVectors=new Map(cases.queries.map((q,i)=>[q.text,responses[1].vectors[i] as number[]]));
const db=openDb(':memory:');
try{
 db.exec("INSERT INTO knowledge_topics(id,domain,title_ar) VALUES ('e5_synthetic_fixture','general','Synthetic retrieval fixture, not reviewed science')");
 db.exec("INSERT INTO knowledge_sources(id,title,url,publisher,source_type,evidence_level,license_status,accessed_at,origin,created_at) VALUES ('e5_synthetic_source','Synthetic test source, not scientific evidence','https://example.invalid/e5-synthetic','Test','other','unknown','unknown','2026-01-01','manual','2026-01-01')");
 const insert=db.prepare("INSERT INTO knowledge_claims(id,topic_id,kind,text_ar,state,origin,created_at,updated_at) VALUES (?,'e5_synthetic_fixture','education',?,'pending_review','curated_seed','2026-01-01','2026-01-01')");
 for(const document of cases.documents){insert.run(document.id,document.text);db.prepare("INSERT INTO knowledge_claim_sources(claim_id,source_id) VALUES (?,'e5_synthetic_source')").run(document.id);}
 // Manual-pending and rejected duplicates must never surface despite exact text identity.
 for(const[id,state]of [['not_reviewed','pending_review'],['rejected_fixture','rejected']]){
  db.prepare("INSERT INTO knowledge_claims(id,topic_id,kind,text_ar,state,origin,created_at,updated_at) VALUES (?,'e5_synthetic_fixture','education',?,?,'manual','2026-01-01','2026-01-01')").run(id,cases.documents[0].text,state);
  db.prepare("INSERT INTO knowledge_claim_sources(claim_id,source_id) VALUES (?,'e5_synthetic_source')").run(id);
 }
 const before=db.prepare('SELECT total_changes() n').get()!.n;
 const lexical=cases.queries.map(query=>({id:query.id,top1:retrieveKnowledgeGraph(db,{query:query.text,limit:6}).claims[0]?.id??null}));
 const encodeCalls:{kind:string;texts:number}[]=[];
 registerSemanticEncoder(db,{id:'corrected-e5-host-sha256:'+actual,dimensions:384,encode(texts,kind){
  encodeCalls.push({kind,texts:texts.length});const lookup=kind==='query'?queryVectors:passageVectors;
  return texts.map(text=>{const value=lookup.get(text);if(!value)throw new Error('UNSEEN_TEXT_REQUIRES_NEW_ACTUAL_INFERENCE');return value;});
 }});
 const ranks=cases.queries.map(query=>{
  const graph=retrieveKnowledgeGraph(db,{query:query.text,limit:6});
  if(graph.retrieval.semantic.status!=='active'||!graph.retrieval.semantic_embeddings)throw new Error('SEMANTIC_LIST_NOT_ACTUALLY_USED');
  if(graph.claims.some(c=>c.id==='not_reviewed'||c.id==='rejected_fixture'||c.review_level!=='none'||c.state!=='pending_review'||c.sources[0]?.id!=='e5_synthetic_source'))throw new Error('RETRIEVAL_CHANGED_AUTHORITY');
  return{id:query.id,language:query.language,expected:query.expected,lexical_top1:lexical.find(row=>row.id===query.id)!.top1,semantic_top1:graph.retrieval.semantic.ids[0]??null,hybrid_top1:graph.claims[0]?.id??null,hybrid_hit1:graph.claims[0]?.id===query.expected,semantic:graph.retrieval.semantic,ranking:graph.claims.map(c=>({id:c.id,score:c.score,review:c.review_level,state:c.state}))};
 });
 if(db.prepare('SELECT total_changes() n').get()!.n!==before)throw new Error('RETRIEVAL_MUTATED_SYNTHETIC_KNOWLEDGE');
 const result={status:ranks.every(r=>r.hybrid_hit1)?'PASS_HOST_SYNTHETIC_RAG_INTEGRATION':'FAIL_HOST_SYNTHETIC_RAG_RANKING',source_commit:process.env.GITHUB_SHA??null,model_sha256:actual,native_processes:evidence?0:1,native_batches:evidence?0:2,reused_actual_native_vectors:Boolean(evidence),encodeCalls,ranks,hits:ranks.filter(r=>r.hybrid_hit1).length,queries:ranks.length,fixture_kind:'Synthetic only, not reviewed scientific evidence',authority_preserved:true,scientific_reasoning_acceptance:false,android_integration:false,production_model_promoted:false};
 writeFileSync(resolve(output,'result.json'),JSON.stringify(result,null,2)+'\n');console.log(JSON.stringify({status:result.status,hits:result.hits,queries:result.queries,android_integration:false}));
 if(!ranks.every(r=>r.hybrid_hit1))process.exitCode=1;
}finally{db.close();}
