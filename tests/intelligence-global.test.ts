// Synthetic fixtures only: no real manufacturer evidence or real inventory asserted.
import test from 'node:test';import assert from 'node:assert/strict';
import '../server/src/intelligence/global-catalog.ts';
import {boot} from './helpers.ts';import {Plan} from '../server/src/intelligence/contracts.ts';import {readProduct} from '../server/src/intelligence/tools.ts';
const sample={name:'منتج عالمي اصطناعي',brand:'SYNTHETIC',ingredients:'Aqua, Glycerin',source_url:'https://example.test/synthetic'};
test('global catalogue: manager writes; drafts/rejections never retrieved, no financial fields or unsafe source URLs',async()=>{const t=await boot();try{
 assert.equal((await t.call('GET','/api/intelligence/global-products')).status,401);
 assert.equal((await t.call('POST','/api/intelligence/global-products',{token:t.staff,body:sample})).status,403);
 assert.equal((await t.call('POST','/api/intelligence/global-products',{body:sample})).status,401);
 for(const body of [{...sample,price:2},{...sample,source_url:'http://example.test'},{...sample,source_url:'https://user:secret@example.test'},{...sample,ingredients:'',review_status:'reviewed'}])assert.equal((await t.call('POST','/api/intelligence/global-products',{token:t.manager,body})).status,400);
 const draft=await t.call('POST','/api/intelligence/global-products',{token:t.manager,body:sample});assert.equal(draft.status,200);assert.equal(draft.json.review_status,'draft');
 assert.equal((await t.call('POST','/api/intelligence/global-products',{token:t.manager,body:{...sample,review_status:'rejected'}})).status,200);
 const r=await t.call('GET','/api/intelligence/global-products',{token:t.staff});assert.deepEqual(r.json.items,[]);
 assert.equal(readProduct(t.db,-draft.json.id,Plan.parse({intent:'consultation'}),'ترطيب'),null);
 assert.equal((await t.call('GET','/api/intelligence/global-products?limit=101',{token:t.manager})).status,400);
 }finally{await t.close();}});
test('reviewed global source stays source information and never claims local availability',async()=>{const t=await boot();try{
 const r=await t.call('POST','/api/intelligence/global-products',{token:t.manager,body:{...sample,review_status:'reviewed'}});assert.equal(r.status,200);assert.equal(r.json.availability,'unknown');
 const rows=(await t.call('GET','/api/intelligence/global-products',{token:t.staff})).json.items;assert.equal(rows.length,1);assert.equal(rows[0].evidence_kind,'unverified_external_information');assert.equal(rows[0].source_independently_verified,false);assert.equal(rows[0].review_scope,'source_transcription_only');assert.ok(rows[0].reviewed_by);assert.ok(rows[0].verified_at);assert.equal(rows[0].availability,'unknown');
 const p=readProduct(t.db,-r.json.id,Plan.parse({intent:'consultation'}),'ترطيب');assert.equal(p?.scope,'global');assert.equal(p?.availability,'unknown');assert.equal(p?.id,-r.json.id);
 const logs=t.db.prepare("SELECT * FROM audit_log WHERE action='global_product_create'").all();assert.equal(logs.length,1);
 }finally{await t.close();}});
test('global catalogue create rolls back when audit fails',async()=>{const t=await boot();try{
 t.db.exec("CREATE TRIGGER fail_global_audit BEFORE INSERT ON audit_log WHEN NEW.action='global_product_create' BEGIN SELECT RAISE(ABORT,'synthetic global audit failure'); END;");
 assert.equal((await t.call('POST','/api/intelligence/global-products',{token:t.manager,body:sample})).status,500);
 assert.equal((t.db.prepare('SELECT COUNT(*) n FROM global_products').get() as {n:number}).n,0);
 }finally{await t.close();}});

test('a retailer URL is not silently classified as manufacturer information',async()=>{const t=await boot();try{
 const r=await t.call('POST','/api/intelligence/global-products',{token:t.manager,body:{...sample,source_url:'https://retailer.example.test/product',review_status:'reviewed'}});
 assert.equal(r.status,200);assert.equal(r.json.evidence_kind,'unverified_external_information');assert.equal(r.json.source_independently_verified,false);assert.equal(r.json.source_provenance_status,'manager_declared_not_independently_verified');
 }finally{await t.close();}});

test('explicit source kinds remain declarations, not scientific verification or inventory',async()=>{const t=await boot();try{
 for(const kind of ['manufacturer_information','retailer_information','crowdsourced_catalogue','unverified_external_information']){
  const r=await t.call('POST','/api/intelligence/global-products',{token:t.manager,body:{...sample,evidence_kind:kind,review_status:'reviewed'}});assert.equal(r.status,200);assert.equal(r.json.evidence_kind,kind);assert.equal(r.json.source_independently_verified,false);assert.equal(r.json.review_scope,'source_transcription_only');
  const row=t.db.prepare('SELECT evidence_kind,review_status FROM global_products WHERE id=?').get(r.json.id) as any;assert.equal(row.evidence_kind,kind);assert.equal(row.review_status,'reviewed');
  const log=t.db.prepare("SELECT detail FROM audit_log WHERE action='global_product_create' AND entity_id=?").get(String(r.json.id)) as{detail:string};const detail=JSON.parse(log.detail);assert.equal(detail.source_kind_declared,true);assert.equal(detail.evidence_kind,kind);assert.equal(detail.source_independently_verified,false);
 }
 const listed=(await t.call('GET','/api/intelligence/global-products',{token:t.staff})).json.items;assert.equal(listed.length,4);assert.ok(listed.every((p:any)=>p.source_provenance_status==='manager_declared_not_independently_verified'&&p.source_independently_verified===false&&p.availability==='unknown'));
 for(const evidence_kind of ['independent_scientific_evidence','peer_reviewed','manufacturer_verified'])assert.equal((await t.call('POST','/api/intelligence/global-products',{token:t.manager,body:{...sample,evidence_kind}})).status,400);
 }finally{await t.close();}});

test('legacy source labels and human transcription review are preserved but not certified',async()=>{const t=await boot();try{
 const originalTime='2026-01-02T00:00:00.000Z';const created=t.db.prepare("INSERT INTO global_products(name,brand,ingredients,source_url,evidence_kind,review_status,reviewed_by,verified_at) VALUES(?,?,?,?,?,'reviewed',1,?)").run(sample.name,sample.brand,sample.ingredients,sample.source_url,'manufacturer_information',originalTime);const id=Number(created.lastInsertRowid);
 const before=t.db.prepare('SELECT * FROM global_products WHERE id=?').get(id);
 const row=(await t.call('GET','/api/intelligence/global-products',{token:t.staff})).json.items.find((p:any)=>p.id===id);assert.equal(row.evidence_kind,'manufacturer_information');assert.equal(row.source_provenance_status,'legacy_label_not_verified');assert.equal(row.source_independently_verified,false);assert.equal(row.verified_at,originalTime);assert.equal(row.review_status,'reviewed');
 assert.deepEqual(t.db.prepare('SELECT * FROM global_products WHERE id=?').get(id),before);assert.equal((t.db.prepare("SELECT COUNT(*) AS n FROM audit_log WHERE action='global_product_create'").get() as{n:number}).n,0);
 }finally{await t.close();}});
