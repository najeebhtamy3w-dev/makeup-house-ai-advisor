/** Explicit CI-only live source transport probe. No production/user DB or private queries. */
import {mkdirSync,writeFileSync} from 'node:fs';import {resolve} from 'node:path';
import {openDb} from '../server/src/db.ts';import {seedKnowledge} from '../server/src/cp07/store.ts';
import {setExternalSearch} from '../server/src/cp07/connectors.ts';import {fetchResearchFindings} from '../server/src/intelligence/research-findings.ts';
if(!process.argv.includes('--online-probe'))throw Error('Explicit --online-probe is required');
const directory=resolve(process.argv[process.argv.indexOf('--online-probe')+1]??'artifacts/research-source-probe');mkdirSync(directory,{recursive:true});
const article={pmid:'43075152',doi:'10.1039/d6ra05909k'}; // Fixed public source selected in retained discovery, not a clinical expected answer.
const db=openDb(':memory:');seedKnowledge(db);setExternalSearch(db,true);const calls:any[]=[];
let report:any={utc:new Date().toISOString(),source_commit:process.env.GITHUB_SHA??null,article,build_gating:false,model_or_scientific_acceptance:false,calls,status:'not_completed'};
try{
 const online=await fetchResearchFindings(db,article,{online:true,timeoutMs:30000,fetch:async(url,options)=>{
  const entry:any={url,started_at:new Date().toISOString()};calls.push(entry);try{const response=await fetch(url,options);entry.http_status=response.status;return response;}catch(e){entry.error=String((e as Error).message);throw e;}
 }});
 report={...report,status:online.status,online};
 if(online.status==='ok'){
  let network=0;const offline=await fetchResearchFindings(db,article,{online:false,fetch:async()=>{network++;throw Error('OFFLINE_NETWORK_FORBIDDEN');}});
  report.offline=offline;report.offline_network_requests=network;report.source_acquisition_verified=offline.status==='ok'&&offline.cached&&network===0&&offline.document?.content_sha256===online.document?.content_sha256;
 }else report.source_acquisition_verified=false;
}catch(e){report={...report,status:'probe_error',error:(e as Error).message,source_acquisition_verified:false};}
finally{db.close();writeFileSync(resolve(directory,'SOURCE_FINDINGS_LIVE.json'),JSON.stringify(report,null,2)+'\n');}
console.log(JSON.stringify({status:report.status,source_acquisition_verified:report.source_acquisition_verified,requests:calls.length,build_gating:false,model_or_scientific_acceptance:false}));
