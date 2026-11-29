/** Real parser/cache/consent/abort boundaries with synthetic licensed JATS, not clinical or live-source acceptance. */
import test from 'node:test';import assert from 'node:assert/strict';
import{openDb}from'../server/src/db.ts';import{seedKnowledge}from'../server/src/cp07/store.ts';import{setExternalSearch,type FetchLike}from'../server/src/cp07/connectors.ts';
import{storeEvidence}from'../server/src/cp07/growth.ts';
import{fetchResearchFindings,parseLicensedResearchAbstract}from'../server/src/intelligence/research-findings.ts';
const at='2026-11-29T00:00:00.000Z',now=Date.parse(at),input={pmid:'12345',doi:'10.1000/test'};
const core=(overrides:Record<string,unknown>={})=>({resultList:{result:[{source:'MED',id:'12345',pmid:'12345',pmcid:'PMC6789',doi:'10.1000/test',title:'Synthetic barrier study.',authorString:'Example A; Example B.',isOpenAccess:'Y',license:'cc by',pubTypeList:{pubType:['Journal Article']},...overrides}]}});
const xml=(license='https://creativecommons.org/licenses/by/4.0/')=>`<?xml version="1.0"?><!DOCTYPE article PUBLIC "JATS" "JATS.dtd"><article article-type="research-article"><front><article-meta><article-id pub-id-type="pmid">12345</article-id><article-id pub-id-type="pmc">6789</article-id><article-id pub-id-type="doi">10.1000/test</article-id><title-group><article-title>Synthetic barrier study.</article-title></title-group><contrib-group>Example A; Example B.</contrib-group><permissions><license xlink:href="${license}"><license-p>Creative Commons terms: attribution required.</license-p></license></permissions><abstract><title>Abstract</title><p>This synthetic study reports uncertain observations, not a clinically verified recommendation.</p></abstract></article-meta></front><body><p>Not returned as abstract evidence.</p></body></article>`;
const fresh=()=>{const db=openDb(':memory:');seedKnowledge(db);setExternalSearch(db,true);return db;};
const response=(body:string)=>({ok:true,status:200,text:async()=>body});
const fixtures=(c=core(),x=xml())=>{const calls:string[]=[];const fetch:FetchLike=async(url)=>{calls.push(url);return response(url.includes('/search?')?JSON.stringify(c):x);};return{fetch,calls};};
const options=(fetch:FetchLike,online=true)=>({fetch,online,nowMs:now,sleep:async()=>{}});

test('licensed exact-identity abstract is unreviewed source text; offline cache revalidates and opens zero network connections',async()=>{
 const db=fresh();try{const f=fixtures();const r=await fetchResearchFindings(db,input,options(f.fetch));assert.equal(r.status,'ok');assert.equal(f.calls.length,2);assert.equal(r.document?.license_id,'CC-BY');assert.equal(r.document?.author_attribution,'Example A; Example B.');assert.equal(r.document?.license_url,'https://creativecommons.org/licenses/by/4.0/');assert.equal(r.document?.review_state,'unreviewed');assert.equal(r.document?.integrity_status,'NOT_ASSESSED');assert.deepEqual(r.document?.scientific_conclusions,[]);assert.deepEqual(r.document?.approved_claim_ids,[]);assert.equal(r.document?.source_text_untrusted,true);assert.ok(!r.document?.abstract.includes('Not returned'));const saved=r.document;
 const cached=await fetchResearchFindings(db,input,options(async()=>{throw Error('NETWORK_MUST_NOT_OPEN');},false));assert.equal(cached.status,'ok');assert.equal(cached.cached,true);assert.equal(cached.requests,0);assert.deepEqual(cached.document,saved);
 assert.equal((db.prepare("SELECT COUNT(*) AS n FROM knowledge_claims WHERE origin='connector'").get() as {n:number}).n,0);
 }finally{db.close();}
});

test('consent disabled, invalid identifier, pre-abort and metadata conflict never open network',async()=>{
 const db=fresh();try{let n=0;const fetch:FetchLike=async()=>{n++;throw Error('NO_NETWORK');};setExternalSearch(db,false);assert.equal((await fetchResearchFindings(db,input,options(fetch))).status,'disabled');setExternalSearch(db,true);assert.equal((await fetchResearchFindings(db,{pmid:'12345 OR skin'},options(fetch))).status,'invalid_identity');assert.equal((await fetchResearchFindings(db,{...input,metadata_conflicts:['DOI mismatch']},options(fetch))).status,'integrity_review_required');const c=new AbortController();c.abort();assert.equal((await fetchResearchFindings(db,input,{...options(fetch),signal:c.signal})).status,'cancelled_or_deadline');assert.equal(n,0);}finally{db.close();}
});

test('OA alone, NC/ND, mixed licensing and differing explicit licence version cannot authorise reuse',async()=>{
 for(const c of [core({license:undefined}),core({license:'cc by-nc'}),core({license:'cc by-nd'}),core({license:'cc by-sa'}),core({license:'cc by 3.0'})]){const db=fresh();try{const f=fixtures(c);const r=await fetchResearchFindings(db,input,options(f.fetch));assert.equal(r.status,'license_not_supported');assert.equal(r.document,null);assert.equal((db.prepare('SELECT COUNT(*) AS n FROM knowledge_cache WHERE key LIKE ?').get('findings:%') as{n:number}).n,0);}finally{db.close();}}
 const db=fresh();try{assert.equal((await fetchResearchFindings(db,input,options(fixtures(core(),xml('https://creativecommons.org/licenses/by-nc/4.0/')).fetch))).status,'license_not_supported');}finally{db.close();}
});

test('core and XML PMID/PMC/DOI/title identities must agree, even if file claims an allowed licence',async()=>{
 for(const [c,x]of [[core({pmid:'54321'}),xml()],[core({doi:'10.1000/other'}),xml()],[core(),xml().replace('>6789<','>9999<')],[core(),xml().replace('>10.1000/test<','>10.1000/other<')],[core(),xml().replace('>12345<','>11111<')],[core(),xml().replace('Synthetic barrier study.','Different title.')]] as [ReturnType<typeof core>,string][]){const db=fresh();try{const r=await fetchResearchFindings(db,input,options(fixtures(c,x).fetch));assert.equal(r.status,'identity_mismatch');assert.equal(r.document,null);}finally{db.close();}}
});

test('retraction, corrections, concerns and existing cross-index quarantine block text, including cached text',async()=>{
 for(const c of [core({pubTypeList:{pubType:['Review','Retracted Publication']}}),core({pubTypeList:{pubType:['Published Erratum']}}),core({commentCorrectionList:{commentCorrection:[{type:'Expression of concern'}]}})]){const db=fresh();try{const r=await fetchResearchFindings(db,input,options(fixtures(c).fetch));assert.equal(r.status,'integrity_review_required');assert.equal(r.document,null);}finally{db.close();}}
 const db=fresh();try{const f=fixtures();assert.equal((await fetchResearchFindings(db,input,options(f.fetch))).status,'ok');db.prepare(`INSERT INTO knowledge_retrievals(source,query_key,title,url,snippet,language,retrieved_at,review_state,publisher,pub_types,license_status,evidence_level,validation,evidence_state) VALUES ('pubmed','skin','Synthetic','https://pubmed.ncbi.nlm.nih.gov/12345/','','en',?,'unreviewed','Fixture','[]','metadata_only','unknown',?,'rejected')`).run(at,JSON.stringify({cross_index_integrity:{publication_types:['Retracted Publication']}}));assert.equal((await fetchResearchFindings(db,input,options(async()=>{throw Error('NO_NETWORK');},false))).status,'integrity_review_required');}finally{db.close();}
});

test('cached body corruption or a requested DOI mismatch never yields offline text',async()=>{
 const db=fresh();try{await fetchResearchFindings(db,input,options(fixtures().fetch));assert.equal((await fetchResearchFindings(db,{...input,doi:'10.1000/wrong'},options(async()=>{throw Error('NO');},false))).status,'cache_invalid');const row=db.prepare('SELECT body FROM knowledge_cache WHERE key=?').get('findings:v1:pmid:12345') as{body:string};const c=JSON.parse(row.body);c.xml=c.xml.replace('uncertain','guaranteed');db.prepare('UPDATE knowledge_cache SET body=? WHERE key=?').run(JSON.stringify(c),'findings:v1:pmid:12345');assert.equal((await fetchResearchFindings(db,input,options(async()=>{throw Error('NO');},false))).status,'cache_invalid');}finally{db.close();}
});

test('body fetch cancellation/deadline is bounded even if a fetch implementation ignores its signal',async()=>{
 const db=fresh();try{const started=Date.now();const r=await fetchResearchFindings(db,input,{...options(async()=>await new Promise(()=>{})),timeoutMs:20});assert.equal(r.status,'cancelled_or_deadline');assert.ok(Date.now()-started<1500);assert.equal(r.document,null);}finally{db.close();}
});

test('XML subset rejects entities, duplicate IDs and missing abstract; CC0 metadata and article terms must agree',()=>{
 assert.throws(()=>parseLicensedResearchAbstract(core(),'<!ENTITY x SYSTEM "file:///etc/passwd">'+xml(),input,at));assert.throws(()=>parseLicensedResearchAbstract(core(),xml().replace('<title-group>','<article-id pub-id-type="pmid">12345</article-id><title-group>'),input,at));assert.throws(()=>parseLicensedResearchAbstract(core(),xml().replace(/<abstract[\s\S]*?<\/abstract>/,''),input,at));const r=parseLicensedResearchAbstract(core({license:'cc0'}),xml('https://creativecommons.org/publicdomain/zero/1.0/'),input,at);assert.equal(r.license_id,'CC0');assert.throws(()=>parseLicensedResearchAbstract(core({license:'cc0'}),xml(),input,at));
});

test('real existing metadata uses semicolon publication types; normal rows stay usable and correction rows quarantine',async()=>{const db=fresh();try{storeEvidence(db,'pubmed','skin',[{title:'Synthetic barrier study.',url:'https://pubmed.ncbi.nlm.nih.gov/12345/',publisher:'Synthetic Journal',published_at:'2024',pub_types:['Review','Journal Article'],snippet:'',affiliation:''}],at,null,null);assert.equal((await fetchResearchFindings(db,input,options(fixtures().fetch))).status,'ok');db.prepare('UPDATE knowledge_retrievals SET pub_types=? WHERE url=?').run('Review; Published Erratum','https://pubmed.ncbi.nlm.nih.gov/12345/');assert.equal((await fetchResearchFindings(db,input,options(async()=>{throw Error("NO");},false))).status,'integrity_review_required');}finally{db.close();}});

test('daily request cap blocks before network and oversized XML is never cached',async()=>{const db=fresh();try{db.prepare('INSERT OR REPLACE INTO knowledge_connector_state(connector,day,calls_today) VALUES (?,?,?)').run('research_findings_europepmc',at.slice(0,10),300);let n=0;const f:FetchLike=async()=>{n++;return response("");};assert.equal((await fetchResearchFindings(db,input,options(f))).status,'rate_limited');assert.equal(n,0);db.prepare('UPDATE knowledge_connector_state SET calls_today=0 WHERE connector=?').run('research_findings_europepmc');const out=await fetchResearchFindings(db,input,options(fixtures(core(),"x".repeat(1000001)).fetch));assert.equal(out.status,'failed');assert.equal(out.document,null);assert.equal((db.prepare('SELECT COUNT(*) AS n FROM knowledge_cache WHERE key LIKE ?').get('findings:%') as{n:number}).n,0);}finally{db.close();}});


test('actual streaming Response cancels on byte overflow before buffering whole XML and never caches',async()=>{
 const db=fresh();try{let cancelled=false,pulls=0;const fetch:FetchLike=async(url)=>url.includes('/search?')?new Response(JSON.stringify(core())):new Response(new ReadableStream<Uint8Array>({pull(controller){pulls++;controller.enqueue(new Uint8Array(65536).fill(120));},cancel(){cancelled=true;}}));const out=await fetchResearchFindings(db,input,options(fetch));assert.equal(out.status,'failed');assert.equal(cancelled,true);assert.ok(pulls<=18);assert.equal((db.prepare('SELECT COUNT(*) AS n FROM knowledge_cache WHERE key LIKE ?').get('findings:%') as{n:number}).n,0);}finally{db.close();}
});

test('stream content-length precheck and external abort both cancel body readers',async()=>{
 for(const mode of ['length','abort']){const db=fresh();try{let cancelled=false;const ac=new AbortController();const fetch:FetchLike=async(url)=>{if(url.includes('/search?'))return new Response(JSON.stringify(core()));return new Response(new ReadableStream<Uint8Array>({pull(){if(mode==='abort')queueMicrotask(()=>ac.abort());},cancel(){cancelled=true;}}),{headers:mode==='length'?{'content-length':'1000001'}:{}});};const out=await fetchResearchFindings(db,input,{...options(fetch),signal:ac.signal});assert.equal(out.status,mode==='abort'?'cancelled_or_deadline':'failed');assert.equal(cancelled,true);assert.equal(out.document,null);}finally{db.close();}}
});

test('JATS pmcid alias, nested explicit license link and typographic dash preserve exact source identity',()=>{
 const variant=xml().replace('pub-id-type="pmc">6789','pub-id-type="pmcid">PMC6789').replace('<license xlink:href="https://creativecommons.org/licenses/by/4.0/">','<license>').replace('Creative Commons terms: attribution required.','<ext-link ext-link-type="uri" xlink:href="https://creativecommons.org/licenses/by/4.0/">Creative Commons attribution terms</ext-link>').replace('Synthetic barrier study.','Synthetic barrier–study.');
 const result=parseLicensedResearchAbstract(core({title:'Synthetic barrier-study.'}),variant,input,at);assert.equal(result.pmcid,'PMC6789');assert.equal(result.license_id,'CC-BY');assert.equal(result.license_url,'https://creativecommons.org/licenses/by/4.0/');
});
test('alternate JATS identifiers or license positions cannot mask conflicting identity or license terms',()=>{
 const conflicting=xml().replace('<article-id pub-id-type="pmc">6789</article-id>','<article-id pub-id-type="pmc">6789</article-id><article-id pub-id-type="pmcid">PMC9999</article-id>');
 assert.throws(()=>parseLicensedResearchAbstract(core(),conflicting,input,at));
 const mixed=xml().replace('Creative Commons terms: attribution required.','<ext-link ext-link-type="uri" xlink:href="https://creativecommons.org/licenses/by-nc/4.0/">Conflicting terms</ext-link>');
 assert.throws(()=>parseLicensedResearchAbstract(core(),mixed,input,at));
 assert.throws(()=>parseLicensedResearchAbstract(core({title:'Different study.'}),xml(),input,at));
});
