/** Authenticated HTTP and consent boundary, using actual SQLite; no live scientific acceptance. */
import test from 'node:test';import assert from 'node:assert/strict';import {boot} from './helpers.ts';
test('licensed findings route requires authentication, strict public identifiers and external consent',async()=>{const t=await boot();try{
 assert.equal((await t.call('POST','/api/intelligence/research/findings',{body:{pmid:'12345'}})).status,401);
 for(const body of [{pmid:'12345 OR secret'},{pmid:'12345',url:'https://evil.test'},{pmid:'12345',price:9},{pmid:'12345',doi:'wrong'}])assert.equal((await t.call('POST','/api/intelligence/research/findings',{token:t.staff,body})).status,400);
 const r=await t.call('POST','/api/intelligence/research/findings',{token:t.staff,body:{pmid:'12345'}});assert.equal(r.status,200);assert.equal(r.json.status,'disabled');assert.equal(r.json.requests,0);assert.equal(r.json.document,null);assert.equal(r.json.used_in_scientific_answer,false);
}finally{await t.close();}});

import {setExternalSearch} from '../server/src/cp07/connectors.ts';
import {fetchResearchFindings} from '../server/src/intelligence/research-findings.ts';
test('authenticated HTTP reads verified licensed cached text with zero external requests and no scientific promotion',async()=>{
 const t=await boot();const originalFetch=globalThis.fetch;let externalRequests=0;try{
  setExternalSearch(t.db,true);
  const metadata={resultList:{result:[{source:'MED',id:'321',pmid:'321',pmcid:'PMC654',doi:'10.1000/fixture',title:'Fixture source.',authorString:'Example Author',isOpenAccess:'Y',license:'cc by',pubTypeList:{pubType:['Journal Article']}}]}};
  const xml='<article article-type="research-article"><front><article-meta><article-id pub-id-type="pmid">321</article-id><article-id pub-id-type="pmc">654</article-id><article-id pub-id-type="doi">10.1000/fixture</article-id><title-group><article-title>Fixture source.</article-title></title-group><permissions><license xlink:href="https://creativecommons.org/licenses/by/4.0/"><license-p>Attribution required.</license-p></license></permissions><abstract><p>Fixture source text reports uncertain observations and makes no approved cosmetic recommendation.</p></abstract></article-meta></front></article>';
  const prepared=await fetchResearchFindings(t.db,{pmid:'321',doi:'10.1000/fixture'},{online:true,sleep:async()=>{},fetch:async url=>new Response(url.includes('fullTextXML')?xml:JSON.stringify(metadata))});
  assert.equal(prepared.status,'ok');
  globalThis.fetch=((url:any,options:any)=>{if(String(url).startsWith('https://www.ebi.ac.uk/')){externalRequests++;return Promise.reject(Error('NO_EXTERNAL_NETWORK'));}return originalFetch(url,options);}) as typeof fetch;
  const r=await t.call('POST','/api/intelligence/research/findings',{token:t.staff,body:{pmid:'321',doi:'10.1000/fixture'}});
  assert.equal(r.status,200);assert.equal(r.json.status,'ok');assert.equal(r.json.cached,true);assert.equal(r.json.requests,0);assert.equal(externalRequests,0);assert.equal(r.json.document.review_state,'unreviewed');assert.deepEqual(r.json.document.approved_claim_ids,[]);assert.deepEqual(r.json.document.scientific_conclusions,[]);assert.equal(r.json.used_in_scientific_answer,false);assert.match(r.json.document.abstract,/uncertain observations/);
 }finally{globalThis.fetch=originalFetch;await t.close();}
});
