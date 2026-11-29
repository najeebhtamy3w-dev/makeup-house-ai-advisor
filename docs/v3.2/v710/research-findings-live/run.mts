import fs from 'node:fs';
import {openDb} from '../../../../server/src/db.ts';
import {seedKnowledge} from '../../../../server/src/cp07/store.ts';
import {setExternalSearch,type FetchLike} from '../../../../server/src/cp07/connectors.ts';
import{fetchResearchFindings}from'../../../../server/src/intelligence/research-findings.ts';
const folder='docs/v3.2/v710/research-findings-live/';const input=JSON.parse(fs.readFileSync(folder+'selected.json','utf8'));const requests:any[]=[];
const transport:FetchLike=async(url,init)=>{if(requests.length>=2)throw Error('LIVE_REQUEST_BUDGET');requests.push({url,started:new Date().toISOString()});const response=await fetch(url,init);Object.assign(requests.at(-1),{status:response.status,content_type:response.headers.get('content-type'),content_length:response.headers.get('content-length')});fs.writeFileSync(folder+'network.json',JSON.stringify(requests,null,2));return response;};
const db=openDb(':memory:');seedKnowledge(db);setExternalSearch(db,true);
try{
 const result=await fetchResearchFindings(db,input,{fetch:transport,online:true,timeoutMs:30000});
 const summarize=(x:any)=>({...x,document:x.document?{...x.document,abstract:undefined,abstract_characters:x.document.abstract.length}:null});
 fs.writeFileSync(folder+'module-result.json',JSON.stringify(summarize(result),null,2)+'\n');
 if(result.status==='ok'){
  const offline=await fetchResearchFindings(db,input,{fetch:async()=>{throw Error('NETWORK_MUST_NOT_OPEN');},online:false});
  fs.writeFileSync(folder+'offline-result.json',JSON.stringify(summarize(offline),null,2)+'\n');
  if(offline.status!=='ok'||!offline.cached||offline.requests!==0||offline.document?.content_sha256!==result.document?.content_sha256)throw Error('OFFLINE_REUSE_FAILED');
 }
 console.log(JSON.stringify({status:result.status,requests:requests.length,pmid:result.document?.pmid,pmcid:result.document?.pmcid,license:result.document?.license_url,abstract_characters:result.document?.abstract.length}));
}finally{db.close();}
