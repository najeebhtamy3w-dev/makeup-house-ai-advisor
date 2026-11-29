/** New seam probe: synthetic plan fixtures, REAL model decisions and actual app validation. */
import {spawn} from 'node:child_process';
import {createInterface} from 'node:readline';
import {appendFileSync,writeFileSync} from 'node:fs';
import {openDb} from '../../../../server/src/db.ts';
import {startConsultation,advanceConsultation} from '../../../../server/src/intelligence/.probe-order-orchestrator.ts';
const out=new URL('./',import.meta.url).pathname;
const binary='/workspace/scratch/94abed0b16f7/context-probe-bin/mh-ai-session';
const model='/workspace/scratch/921845f84f0b/toolchain/native-recovery/qwen35-2b.gguf';
const cases=[
 {id:'new-preference-ack',question:'أنا أفضل العبوة الصغيرة والقوام الجِل؛ هذه تفضيلات فقط، لا تختار لي منتجًا الآن.'},
 {id:'new-yemeni-correction-ack',previous:'كنت أفضّل العبوة الصغيرة والقوام الجل.',question:'عدّلت طلبي: العبوة الكبيرة بدل الصغيرة، وخلي القوام جل زي ما قلت لك. ما أبغاش ترشيح الآن.'}
];
writeFileSync(out+'protocol.json',JSON.stringify({scope:'Host actual cached Qwen3.5-2B, actual start/advance tools and validation; SYNTHETIC plan routing and seeded previous clarification; not autonomous planning, Android/JNI, full advisor or field acceptance',candidate:'ONLY decisionSchema JSON example key order aligned to native GBNF; all production instructions and guards unchanged',hypothesis:'The JSON example lists response_segments before next_tools, but the native grammar requires next_tools then optional response_segments. Aligning example order may reduce omitted segments without changing policy or grammar.',cases,max_native_calls:2,model,binary,source_commit:'952972cc9a6979b650870f174820f49645c290bc'},null,2)+'\n');
const native=spawn(binary,[model],{stdio:['pipe','pipe','pipe']});
native.stderr.on('data',b=>appendFileSync(out+'native-stderr.log',b));
let pending:any,seq=0;
const lines=createInterface({input:native.stdout});
lines.on('line',line=>{appendFileSync(out+'native-responses.jsonl',line+'\n');try{const r=JSON.parse(line);if(pending&&r.id===pending.id){clearTimeout(pending.timer);pending.resolve(r);pending=null;}}catch{}});
native.on('exit',(code,signal)=>{appendFileSync(out+'process.jsonl',JSON.stringify({code,signal})+'\n');if(pending){pending.reject(Error('native_exit_'+code));pending=null;}});
const infer=(r:any)=>new Promise<any>((resolve,reject)=>{if(seq>=2)throw Error('PROBE_CALL_LIMIT');const id=++seq;const request={id,prompt:r.prompt,task:r.task,max_tokens:r.max_tokens,allowed_claim_ids:r.allowed_claim_ids,allowed_product_ids:r.allowed_product_ids};appendFileSync(out+'native-requests.jsonl',JSON.stringify(request)+'\n');pending={id,resolve,reject,timer:setTimeout(()=>{native.kill();reject(Error('native_timeout'));},170000)};native.stdin.write(JSON.stringify(request)+'\n');});
const results=[];
try{
 for(const c of cases){const db=openDb(':memory:');try{
  db.prepare("INSERT INTO users(id,username,display_name,role,password_hash,created_at) VALUES (1,'probe-context','اختبار','staff','fixture-not-password',?)").run(new Date().toISOString());
  let session:string|undefined;
  if(c.previous){const previous=startConsultation(db,1,{message:c.previous});session=previous.session_id;const seeded=advanceConsultation(db,1,{ticket:previous.ticket,raw:JSON.stringify({intent:'clarify',update_fields:[],question:'هل تريد وصف تفضيلاتك فقط؟'})});appendFileSync(out+'fixtures.jsonl',JSON.stringify({case:c.id,role:'SYNTHETIC_PREVIOUS_CLARIFICATION',result:seeded})+'\n');}
  const start=startConsultation(db,1,{message:c.question,...session?{session_id:session}:{}});
  let result=advanceConsultation(db,1,{ticket:start.ticket,raw:JSON.stringify({intent:'consultation',update_fields:[],tools:[{name:'retrieve_conversation_context'}]})});
  appendFileSync(out+'fixtures.jsonl',JSON.stringify({case:c.id,role:'SYNTHETIC_TOOL_PLAN',start,result})+'\n');
  let calls=0;
  while(result.kind==='request_model'&&calls<1&&seq<2){const raw=await infer(result);calls++;const before=result;result=advanceConsultation(db,1,{ticket:result.ticket,raw:raw.text??'',model_started:true,...raw.metrics?{native_metrics:{...raw.metrics,runtime:'HOST_NATIVE_ADAPTER_NOT_ANDROID'}}:{},...raw.error?{failure:raw.error}:{}});appendFileSync(out+'validation.jsonl',JSON.stringify({case:c.id,call:calls,request:before,raw,result})+'\n');}
  const row={case:c.id,question:c.question,calls,result};results.push(row);appendFileSync(out+'results.jsonl',JSON.stringify(row)+'\n');
 }finally{db.close();}}
 writeFileSync(out+'summary.json',JSON.stringify({native_calls:seq,results},null,2)+'\n');
}finally{lines.close();native.kill();}
