import {z} from 'zod';
import {audit,now,type DB} from '../db.ts';
import {route} from '../http.ts';

const text=(max:number)=>z.string().trim().max(max).refine(s=>!/[\u0000-\u0008\u000b\u000c\u000e-\u001f\u007f]/.test(s),'نص غير صالح');
const sourceKinds=['unverified_external_information','manufacturer_information','retailer_information','crowdsourced_catalogue'] as const;
const sourceKind=z.enum(sourceKinds);
const input=z.object({name:text(200).refine(s=>s.length>0),brand:text(100).default(''),product_type:text(100).default(''),ingredients:text(5000).default(''),source_url:z.string().trim().max(2000).url().refine(s=>{try{const u=new URL(s);return u.protocol==='https:'&&!u.username&&!u.password;}catch{return false;}},'يلزم رابط HTTPS دون بيانات دخول'),evidence_kind:sourceKind.default('unverified_external_information'),review_status:z.enum(['draft','reviewed','rejected']).default('draft')}).strict().refine(p=>p.review_status!=='reviewed'||p.ingredients.trim().length>0,{message:'يلزم توثيق المكونات قبل مراجعة المعلومات',path:['ingredients']});
function provenance(db:DB,p:{id:number;evidence_kind:string}){
 const row=db.prepare("SELECT detail FROM audit_log WHERE action='global_product_create' AND entity='global_product' AND entity_id=? ORDER BY id DESC LIMIT 1").get(String(p.id)) as {detail:string}|undefined;
 let declared=false;try{const d=JSON.parse(row?.detail??'{}');declared=d.source_kind_declared===true&&d.evidence_kind===p.evidence_kind&&sourceKind.safeParse(p.evidence_kind).success;}catch{/* Existing records retain their data but are not certified by a legacy label. */}
 return{source_provenance_status:declared?'manager_declared_not_independently_verified':'legacy_label_not_verified',source_independently_verified:false,review_scope:'source_transcription_only'};
}
/** Human review confirms transcription of source information, never independent scientific evidence or local stock. */
route('POST','/api/intelligence/global-products','manager',async c=>{
 const p=input.parse(await c.body()),reviewed=p.review_status==='reviewed';
 c.db.exec('BEGIN');
 try{
  const result=c.db.prepare("INSERT INTO global_products(name,brand,product_type,ingredients,source_url,evidence_kind,review_status,reviewed_by,verified_at) VALUES(?,?,?,?,?,?,?,?,?)").run(p.name,p.brand,p.product_type,p.ingredients,p.source_url,p.evidence_kind,p.review_status,reviewed?c.user!.id:null,reviewed?now():null);
  const id=Number(result.lastInsertRowid);
  audit(c.db,c.user!.id,'global_product_create','global_product',id,JSON.stringify({review_status:p.review_status,evidence_kind:p.evidence_kind,source_kind_declared:true,source_independently_verified:false,review_scope:'source_transcription_only'}));
  const origin=provenance(c.db,{id,evidence_kind:p.evidence_kind});
  c.db.exec('COMMIT');
  return {id,review_status:p.review_status,evidence_kind:p.evidence_kind,availability:'unknown',...origin};
 }catch(e){c.db.exec('ROLLBACK');throw e;}
});
route('GET','/api/intelligence/global-products','any',c=>{
 const limit=z.coerce.number().int().min(1).max(100).parse(c.query.get('limit')??50);
 const items=c.db.prepare("SELECT * FROM global_products WHERE review_status='reviewed' ORDER BY id DESC LIMIT ?").all(limit).map(p=>({...p,availability:'unknown',scope:'global',...provenance(c.db,p as {id:number;evidence_kind:string})}));
 return {items,limit,notice:'مراجعة نقل البيانات وتصنيف مصدرها لا تثبت تحققًا مستقلًا أو دليلًا علميًا أو توفرًا محليًا'};
});
