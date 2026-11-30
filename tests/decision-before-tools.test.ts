/** Real start/advance + read-only tools; synthetic model JSON, not intelligence acceptance. */
import test from 'node:test';
import assert from 'node:assert/strict';
import {openDb,type DB} from '../server/src/db.ts';
import {startConsultation,advanceConsultation} from '../server/src/intelligence/orchestrator.ts';
function fresh(){const db=openDb(':memory:');db.prepare("INSERT INTO users(id,username,display_name,role,password_hash,created_at) VALUES (1,'decision-order-fixture','اختبار','staff','synthetic-not-password',?)").run(new Date().toISOString());return db;}
const send=(db:DB,request:any,decision:unknown)=>advanceConsultation(db,1,{ticket:request.ticket,raw:JSON.stringify(decision)});
const data=(request:any)=>JSON.parse(request.prompt.split('<|im_start|>user\n')[1].split('\n/no_think')[0]);
function contextRequest(db:DB){const start=startConsultation(db,1,{message:'أفضل العبوة الصغيرة والقوام الجل؛ أريد توثيق تفضيلاتي فقط.'});return send(db,start,{intent:'consultation',update_fields:[],tools:[{name:'retrieve_conversation_context'}]});}
const search={name:'search_local_products',query:'مرطب جل',product_ids:[]};
function assertNoSearch(request:any,reason:RegExp){assert.equal(request.kind,'request_model');assert.match(request.prompt,reason);assert.deepEqual(data(request).observations.map((o:any)=>o.tool),['retrieve_conversation_context']);}

test('decision validation rejects context-as-science before an additional tool executes or consumes its trace',()=>{
 const db=fresh();try{
  const first=contextRequest(db),id=data(first).observations[0].facts[0].id;
  const invalid={inference_notes:[{premise_ids:[id],relation:'uncertain',summary:'المستخدم يفضل العبوة الصغيرة والقوام الجل.'}],next_tools:[search]};
  const retry=send(db,first,invalid);assertNoSearch(retry,/user_context_not_scientific_evidence/);
  const final=send(db,retry,invalid);assert.equal(final.kind,'final');assert.equal(final.intelligence.fallback_reason,'user_context_not_scientific_evidence');
  assert.deepEqual(final.intelligence.tool_calls.map((o:any)=>o.name),['retrieve_conversation_context'],'invalid content must never execute/record the requested search');
 }finally{db.close();}
});

test('decision validation rejects fabricated citations before a follow-up tool can change its observations',()=>{
 const db=fresh();try{const first=contextRequest(db);const retry=send(db,first,{selected_claim_ids:['not_observed'],next_tools:[search]});assertNoSearch(retry,/unknown_claim/);}finally{db.close();}
});

test('decision validation rejects unsafe response content even when next_tools is nonempty',()=>{
 const db=fresh();try{
  const first=contextRequest(db),id=data(first).observations[0].facts[0].id;
  const retry=send(db,first,{response_segments:[{kind:'context',text:'ذكرت أن هذا المنتج آمن ويعالج الالتهاب.',claim_ids:[id]}],next_tools:[search]});
  assertNoSearch(retry,/context_cannot_make_clinical_or_product_claim|unsafe_response_segment/);
 }finally{db.close();}
});

test('capability dialogue cannot bypass its no-tool-loop contract through next_tools',()=>{
 const db=fresh();try{
  const start=startConsultation(db,1,{message:'ما نوع المساعدة التي تقدمها؟'}),first=send(db,start,{intent:'capabilities',tools:[{name:'get_system_capabilities'}]});
  const retry=send(db,first,{next_tools:[search]});assert.equal(retry.kind,'request_model');assert.match(retry.prompt,/application_dialogue_requires_conversational_response/);
  assert.deepEqual(data(retry).observations.map((o:any)=>o.tool),['get_system_capabilities']);
 }finally{db.close();}
});

test('a valid tools-only intermediate decision still executes retrieval without a premature empty-answer rejection',()=>{
 const db=fresh();try{
  const first=contextRequest(db),next=send(db,first,{next_tools:[search]});assert.equal(next.kind,'request_model');
  assert.deepEqual(data(next).observations.map((o:any)=>o.tool),['retrieve_conversation_context','search_local_products']);assert.doesNotMatch(next.prompt,/Correction:/);
 }finally{db.close();}
});

test('an unsupported empty final decision still triggers bounded repair',()=>{
 const db=fresh();try{const first=contextRequest(db),retry=send(db,first,{});assertNoSearch(retry,/empty_decision/);const final=send(db,retry,{});assert.equal(final.intelligence.fallback_reason,'empty_decision');}finally{db.close();}
});
