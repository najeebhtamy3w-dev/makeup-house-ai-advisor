/** Licensed source-text acquisition, not scientific synthesis or claim approval.
 * Europe PMC REST is an authorised retrieval channel; OA is NOT a licence.
 * Only explicit CC-BY/CC0 terms in both core metadata and article XML are admitted.
 */
import { createHash } from 'node:crypto';
import type { DB } from '../db.ts';
import { externalSearchEnabled, type FetchLike } from '../cp07/connectors.ts';
import { publicationIntegrity } from '../cp07/validate.ts';

export interface ResearchFindingsInput { pmid:string; doi?:string; metadata_conflicts?:string[] }
export interface ResearchFindingsEnvironment { fetch:FetchLike; online:boolean; signal?:AbortSignal; timeoutMs?:number; nowMs?:number; sleep?:(ms:number)=>Promise<void> }
export type FindingsStatus='ok'|'disabled'|'offline'|'invalid_identity'|'identity_mismatch'|'license_not_supported'|'integrity_review_required'|'not_open_access'|'abstract_unavailable'|'cache_invalid'|'rate_limited'|'cancelled_or_deadline'|'failed';
export interface ResearchFindingsDocument {
 pmid:string;pmcid:string;doi:string|null;title:string;author_attribution:string;abstract:string;
 source_url:string;metadata_url:string;license_url:string;license_id:'CC-BY'|'CC0';
 retrieved_at:string;content_sha256:string;review_state:'unreviewed';integrity_status:'NOT_ASSESSED';
 source_text_untrusted:true;scientific_conclusions:never[];approved_claim_ids:never[];
}
export interface ResearchFindingsResult {status:FindingsStatus;document:ResearchFindingsDocument|null;cached:boolean;requests:number;warnings:string[]}
type FindingsResponse=Awaited<ReturnType<FetchLike>>&{body?:{getReader():{read():Promise<{done:boolean;value?:Uint8Array}>;cancel(reason?:unknown):Promise<unknown>;releaseLock?():void}}|null};
const MAX_XML=1_000_000,MAX_CORE=250_000,CACHE_MS=30*86400_000,CONNECTOR='research_findings_europepmc';
const hash=(s:string)=>createHash('sha256').update(s).digest('hex');
const doi=(s:unknown)=>typeof s==='string'&&/^10\.\d{4,9}\/[^\s<>]+$/i.test(s.trim())?s.trim().toLowerCase():null;
const pmid=(s:unknown)=>typeof s==='string'&&/^\d{1,12}$/.test(s)?s:null;
const fault=(status:FindingsStatus):never=>{throw Object.assign(Error(status),{status});};
const decode=(s:string)=>s.replace(/&#(?:x([0-9a-f]+)|(\d+));/gi,(_,hex,dec)=>{const n=parseInt(hex??dec,hex?16:10);return n>0&&n<=0x10ffff&&!(n>=0xd800&&n<=0xdfff)?String.fromCodePoint(n):'\uFFFD';}).replace(/&lt;/g,'<').replace(/&gt;/g,'>').replace(/&quot;/g,'"').replace(/&apos;/g,"'").replace(/&amp;/g,'&');
const text=(s:string)=>decode(s.replace(/<[^>]*>/g,' ')).replace(/\s+/g,' ').trim();
const attr=(s:string,n:string)=>{const m=s.match(new RegExp('(?:^|\\s)'+n+'\\s*=\\s*(["\\\'])([\\s\\S]*?)\\1','i'));return m?decode(m[2]!):null;};
function one(xml:string,tag:string):string{
 const items=[...xml.matchAll(new RegExp('<'+tag+'(?:\\s[^>]*)?>([\\s\\S]*?)<\\/'+tag+'>','gi'))];
 if(items.length!==1)fault('identity_mismatch');return items[0]![1]!;
}
function coreRecord(payload:unknown,input:ResearchFindingsInput):any{
 const p=payload as any,rows=p?.resultList?.result;
 if(!Array.isArray(rows)||rows.length!==1)fault('identity_mismatch');
 const r=rows[0];if(r.source!=='MED'||String(r.id)!==input.pmid||String(r.pmid)!==input.pmid)fault('identity_mismatch');
 if(input.doi&&doi(r.doi)!==doi(input.doi))fault('identity_mismatch');
 if(typeof r.doi==='string'&&!doi(r.doi))fault('identity_mismatch');
 const types=r.pubTypeList?.pubType;
 if(!Array.isArray(types)||types.some((v:unknown)=>typeof v!=='string')||publicationIntegrity(types)!=='NOT_ASSESSED')fault('integrity_review_required');
 // Missing flags do NOT certify publication integrity. Any supplied linked correction/concern needs review.
 if(r.isRetracted===true||r.isRetracted==='Y'||(r.commentCorrectionList!=null&&Object.keys(r.commentCorrectionList).length>0))fault('integrity_review_required');
 if(r.isOpenAccess!=='Y'||!/^PMC\d{1,12}$/.test(r.pmcid??''))fault('not_open_access');
 if(typeof r.license!=='string'||!/^cc(?:[ -]?by(?:\s+[1-4]\.0)?|0(?:\s+1\.0)?)$/i.test(r.license.trim()))fault('license_not_supported');
 if(typeof r.title!=='string'||!text(r.title)||r.title.length>1500)fault('identity_mismatch');
 return r;
}
function extract(r:any,xml:string,input:ResearchFindingsInput,retrieved:string):ResearchFindingsDocument{
 if(xml.length>MAX_XML||/<!ENTITY|<!DOCTYPE[^>]*\[|<script\b/i.test(xml))fault('failed');
 // Deliberately bounded JATS subset. No DTD/entity expansion, external resource loading or heuristic article identity.
 const front=one(xml,'front'),meta=one(front,'article-meta');
 const ids=[...meta.matchAll(/<article-id\b([^>]*)>([\s\S]*?)<\/article-id>/gi)];
 const id=(kind:string)=>{const a=ids.filter(m=>attr(m[1]!,'pub-id-type')===kind).map(m=>text(m[2]!));if(a.length!==1)fault('identity_mismatch');return a[0]!;};
 const pmcIds=ids.filter(m=>['pmc','pmcid'].includes(attr(m[1]!,'pub-id-type')??'')).map(m=>'PMC'+text(m[2]!).replace(/^PMC/,''));
 if(id('pmid')!==input.pmid||!pmcIds.length||pmcIds.some(v=>!/^PMC\d{1,12}$/.test(v)||v!==r.pmcid))fault('identity_mismatch');
 const xmlDoi=ids.filter(m=>attr(m[1]!,'pub-id-type')==='doi').map(m=>doi(text(m[2]!)));
 if(xmlDoi.length>1||(r.doi&&xmlDoi[0]!==doi(r.doi))||(input.doi&&xmlDoi[0]!==doi(input.doi)))fault('identity_mismatch');
 const articleAttrs=xml.match(/<article\b([^>]*)>/i)?.[1]??'';
 if(/retract|correction|erratum|expression.of.concern/i.test(attr(articleAttrs,'article-type')??''))fault('integrity_review_required');
 if(/<related-article\b[^>]*(?:retract|correct|concern)/i.test(meta))fault('integrity_review_required');
 const permissions=one(meta,'permissions'),licenses=[...permissions.matchAll(/<license\b([^>]*)>([\s\S]*?)<\/license>/gi)];
 if(licenses.length!==1)fault('license_not_supported');
 const direct=attr(licenses[0]![1]!,'xlink:href')??attr(licenses[0]![1]!,'href');
 const linked=[...licenses[0]![2]!.matchAll(/<ext-link\b([^>]*)>[\s\S]*?<\/ext-link>/gi)].filter(m=>attr(m[1]!,'ext-link-type')==='uri').map(m=>attr(m[1]!,'xlink:href')??attr(m[1]!,'href'));
 const terms=[...new Set([...(direct?[direct]:[]),...linked])];
 if(terms.length!==1||typeof terms[0]!=='string')fault('license_not_supported');
 const href=terms[0]!;
 const matched=href?.match(/^https?:\/\/creativecommons\.org\/(licenses\/by\/(?:1\.0|2\.0|2\.5|3\.0|4\.0)|publicdomain\/zero\/1\.0)\/(?:deed\.[a-z-]+)?$/i);
 if(!matched)fault('license_not_supported');
 const licenseId=matched![1]!.startsWith('publicdomain/')?'CC0':'CC-BY';
 if((licenseId==='CC0')!==/^cc0/i.test(r.license.trim()))fault('license_not_supported');
 const coreVersion=r.license.match(/([1-4]\.0)/)?.[1];if(coreVersion&&!href!.includes('/'+coreVersion+'/'))fault('license_not_supported');
 const title=text(one(meta,'article-title'));
 // Typography-only normalization, after exact PMID/PMC/DOI checks; never fuzzy title matching.
 const titleKey=(v:string)=>text(v).normalize('NFKC').replace(/[\u2010-\u2015\u2212]/g,'-').toLowerCase().replace(/[.\s]+$/,'');
 if(titleKey(r.title)!==titleKey(title))fault('identity_mismatch');
 const abstracts=[...meta.matchAll(/<abstract\b([^>]*)>([\s\S]*?)<\/abstract>/gi)].filter(m=>!attr(m[1]!,'abstract-type'));
 if(abstracts.length!==1)fault('abstract_unavailable');
 const abstract=text(abstracts[0]![2]!);if(abstract.length<30||abstract.length>20000)fault('abstract_unavailable');
 return{pmid:input.pmid,pmcid:r.pmcid,doi:doi(r.doi),title,author_attribution:typeof r.authorString==='string'?r.authorString.slice(0,2000):'Authors: see source article',abstract,source_url:`https://europepmc.org/articles/${r.pmcid}`,metadata_url:`https://www.ebi.ac.uk/europepmc/webservices/rest/search?query=${encodeURIComponent('EXT_ID:'+input.pmid+' AND SRC:MED')}&format=json&resultType=core&pageSize=1`,license_url:href!,license_id:licenseId,retrieved_at:retrieved,content_sha256:hash(abstract),review_state:'unreviewed',integrity_status:'NOT_ASSESSED',source_text_untrusted:true,scientific_conclusions:[],approved_claim_ids:[]};
}
function locallyQuarantined(db:DB,input:ResearchFindingsInput):boolean{
 const rows=db.prepare('SELECT pub_types,validation FROM knowledge_retrievals WHERE url=?').all(`https://pubmed.ncbi.nlm.nih.gov/${input.pmid}/`) as {pub_types:string;validation:string}[];
 return rows.some(row=>{try{const t=row.pub_types.trim().startsWith('[')?JSON.parse(row.pub_types):row.pub_types.split(';').map(s=>s.trim()).filter(Boolean);const v=JSON.parse(row.validation);return !Array.isArray(t)||t.some(x=>typeof x!=='string')||publicationIntegrity(t)!=='NOT_ASSESSED'||Boolean(v.cross_index_integrity)||(['RETRACTED_FLAG','RETRACTION_NOTICE','CONCERN_NOTICE','CORRECTION_NOTICE'].includes(v.integrity_status));}catch{return true;}});
}
/** Pure parser exported for transparent cache validation and fixture tests; never marks evidence as approved. */
export function parseLicensedResearchAbstract(core:unknown,xml:string,input:ResearchFindingsInput,retrievedAt:string):ResearchFindingsDocument{
 if(!pmid(input.pmid)||(input.doi&&!doi(input.doi)))fault('invalid_identity');
 return extract(coreRecord(core,input),xml,input,retrievedAt);
}
export async function fetchResearchFindings(db:DB,input:ResearchFindingsInput,env:ResearchFindingsEnvironment):Promise<ResearchFindingsResult>{
 const out:ResearchFindingsResult={status:'failed',document:null,cached:false,requests:0,warnings:['نص مصدر غير مراجع، وليس استنتاجًا علميًا أو توصية. غياب علامة السحب لا يثبت سلامة المنشور.','إعادة الاستخدام مشروطة بترخيص المقال وإبقاء نسبته للمؤلفين والمصدر.']};
 const fail=(status:FindingsStatus)=>({...out,status});
 if(!pmid(input.pmid)||(input.doi&&!doi(input.doi)))return fail('invalid_identity');
 if(!externalSearchEnabled(db))return fail('disabled');
 if(input.metadata_conflicts?.length||locallyQuarantined(db,input))return fail('integrity_review_required');
 if(env.signal?.aborted)return fail('cancelled_or_deadline');
 const now=env.nowMs??Date.now(),key='findings:v1:pmid:'+input.pmid;
 const hit=db.prepare('SELECT body,fetched_at FROM knowledge_cache WHERE key=?').get(key) as {body:string;fetched_at:string}|undefined;
 if(hit){try{
  const c=JSON.parse(hit.body);if(c.version!==1||typeof c.xml!=='string'||c.xml.length>MAX_XML||typeof c.sha256!=='string'||hash(JSON.stringify(c.core)+'\n'+c.xml)!==c.sha256||!Number.isFinite(Date.parse(hit.fetched_at))||now-Date.parse(hit.fetched_at)>CACHE_MS||Date.parse(hit.fetched_at)>now+60000)throw Error('cache');
  out.document=parseLicensedResearchAbstract(c.core,c.xml,input,hit.fetched_at);out.cached=true;return{...out,status:'ok'};
 }catch{if(!env.online)return fail('cache_invalid');}}
 if(!env.online)return fail('offline');
 const ac=new AbortController(),stop=()=>ac.abort();env.signal?.addEventListener('abort',stop,{once:true});
 const timer=setTimeout(stop,Math.max(20,Math.min(env.timeoutMs??12000,30000)));
 const check=()=>{if(ac.signal.aborted)fault('cancelled_or_deadline');};
 const sleep=env.sleep??((ms:number)=>new Promise<void>(resolve=>setTimeout(resolve,ms)));
 async function request(url:string,max:number){
  check();if(out.requests>=2)fault('failed');
  db.prepare('INSERT OR IGNORE INTO knowledge_connector_state(connector) VALUES (?)').run(CONNECTOR);
  const state=db.prepare('SELECT day,calls_today,last_call_at FROM knowledge_connector_state WHERE connector=?').get(CONNECTOR) as {day:string|null;calls_today:number;last_call_at:string|null};
  const day=new Date(now).toISOString().slice(0,10),calls=state.day===day?state.calls_today:0;if(calls>=300)fault('rate_limited');
  const wait=state.last_call_at?500-((env.nowMs??Date.now())-Date.parse(state.last_call_at)):0;if(wait>0)await sleep(wait);check();
  const reserved=db.prepare('UPDATE knowledge_connector_state SET calls_today=CASE WHEN day=? THEN calls_today+1 ELSE 1 END,day=?,last_call_at=? WHERE connector=? AND (day IS NULL OR day<>? OR calls_today<300)').run(day,day,new Date(env.nowMs??Date.now()).toISOString(),CONNECTOR,day);if(!Number(reserved.changes))fault('rate_limited');out.requests++;
  let rejectAbort:()=>void=()=>{};const aborted=new Promise<never>((_,reject)=>{rejectAbort=()=>reject(Object.assign(Error('cancelled_or_deadline'),{status:'cancelled_or_deadline'}));ac.signal.addEventListener('abort',rejectAbort,{once:true});});
  try{
   const response=await Promise.race([env.fetch(url,{signal:ac.signal}),aborted]) as FindingsResponse;if(!response.ok)fault('failed');
   const reader=response.body?.getReader();let complete=false;
   try{
    const announced=response.headers?.get('content-length');if(announced&&/^\d+$/.test(announced)&&Number(announced)>max)fault('failed');
    if(reader){
     const decoder=new TextDecoder('utf-8',{fatal:true});const parts:string[]=[];let bytes=0;
     while(true){const chunk=await Promise.race([reader.read(),aborted]);check();if(chunk.done){complete=true;break;}if(!(chunk.value instanceof Uint8Array))fault('failed');const value=chunk.value as Uint8Array;bytes+=value.byteLength;if(bytes>max)fault('failed');parts.push(decoder.decode(value,{stream:true}));}
     parts.push(decoder.decode());return parts.join('');
    }
    // Legacy FetchLike adapters expose text() only: their transport owns allocation; enforce post-read bytes.
    const body=await Promise.race([response.text(),aborted]);check();if(new TextEncoder().encode(body).byteLength>max)fault('failed');complete=true;return body;
   }finally{if(reader){if(!complete)void reader.cancel('research response cancelled or size exceeded').catch(()=>{});try{reader.releaseLock?.();}catch{}}}
  }finally{ac.signal.removeEventListener('abort',rejectAbort);}
 }
 try{
  const metadataUrl=`https://www.ebi.ac.uk/europepmc/webservices/rest/search?query=${encodeURIComponent('EXT_ID:'+input.pmid+' AND SRC:MED')}&format=json&resultType=core&pageSize=1`;
  const core=JSON.parse(await request(metadataUrl,MAX_CORE));const r=coreRecord(core,input);
  const xml=await request(`https://www.ebi.ac.uk/europepmc/webservices/rest/${r.pmcid}/fullTextXML`,MAX_XML);
  out.document=parseLicensedResearchAbstract(core,xml,input,new Date(now).toISOString());check();
  db.prepare('INSERT OR REPLACE INTO knowledge_cache(key,body,fetched_at) VALUES (?,?,?)').run(key,JSON.stringify({version:1,core,xml,sha256:hash(JSON.stringify(core)+'\n'+xml)}),new Date(now).toISOString());
  return{...out,status:'ok'};
 }catch(e){out.document=null;const status=(e as {status?:FindingsStatus}).status;return fail(ac.signal.aborted?'cancelled_or_deadline':status??'failed');}
 finally{clearTimeout(timer);env.signal?.removeEventListener('abort',stop);}
}
