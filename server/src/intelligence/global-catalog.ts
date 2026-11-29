import {z} from 'zod';
import {audit,now,type DB} from '../db.ts';
import {route,HttpError} from '../http.ts';

const text=(max:number)=>z.string().trim().max(max).refine(s=>!/[\u0000-\u0008\u000b\u000c\u000e-\u001f\u007f]/.test(s),'نص غير صالح');
const sourceKinds=['unverified_external_information','manufacturer_information','retailer_information','crowdsourced_catalogue'] as const;
const sourceKind=z.enum(sourceKinds);
const input=z.object({name:text(200).refine(s=>s.length>0),brand:text(100).default(''),product_type:text(100).default(''),ingredients:text(5000).default(''),source_url:z.string().trim().max(2000).url().refine(s=>{try{const u=new URL(s);return u.protocol==='https:'&&!u.username&&!u.password;}catch{return false;}},'يلزم رابط HTTPS دون بيانات دخول'),evidence_kind:sourceKind.default('unverified_external_information'),review_status:z.enum(['draft','reviewed','rejected']).default('draft')}).strict().refine(p=>p.review_status!=='reviewed'||p.ingredients.trim().length>0,{message:'يلزم توثيق المكونات قبل مراجعة المعلومات',path:['ingredients']});
function provenance(db:DB,p:{id:number;evidence_kind:string}){
 const row=db.prepare("SELECT detail FROM audit_log WHERE action IN ('global_product_create','global_product_update') AND entity='global_product' AND entity_id=? ORDER BY id DESC LIMIT 1").get(String(p.id)) as {detail:string}|undefined;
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
 const reviewStatus=z.enum(['reviewed','draft','rejected']).parse(c.query.get('review_status')??'reviewed');
 if(reviewStatus!=='reviewed'&&c.user!.role!=='manager')throw new HttpError(403,'المسودات والمعلومات المرفوضة للمدير فقط');
 const items=c.db.prepare("SELECT * FROM global_products WHERE review_status=? ORDER BY id DESC LIMIT ?").all(reviewStatus,limit).map(p=>({...p,availability:'unknown',scope:'global',...provenance(c.db,p as {id:number;evidence_kind:string})}));
 return {items,limit,review_status:reviewStatus,notice:'مراجعة نقل البيانات وتصنيف مصدرها لا تثبت تحققًا مستقلًا أو دليلًا علميًا أو توفرًا محليًا'};
});

/** Explicit confirmed source correction. Stable global IDs never become local inventory IDs. */
route('PUT','/api/intelligence/global-products/:id','manager',async c=>{
 const id=Number(c.params.id);if(!/^\d+$/.test(c.params.id)||!Number.isSafeInteger(id)||id<1)throw new HttpError(400,'معرّف منتج عالمي غير صالح');
 const request=z.object({confirmed:z.literal(true),expected_version:z.number().int().min(1),product:input}).strict().parse(await c.body());
 const p=request.product,reviewed=p.review_status==='reviewed';
 c.db.exec('BEGIN');
 try{
  const before=c.db.prepare('SELECT * FROM global_products WHERE id=?').get(id) as {id:number;version:number;evidence_kind:string}|undefined;
  if(!before)throw new HttpError(404,'السجل العالمي غير موجود');
  if(before.version!==request.expected_version)throw new HttpError(409,'تغير السجل؛ أعد تحميله وراجع تصحيحك قبل الحفظ');
  const changed=c.db.prepare('UPDATE global_products SET name=?,brand=?,product_type=?,ingredients=?,source_url=?,evidence_kind=?,review_status=?,reviewed_by=?,verified_at=?,version=version+1 WHERE id=? AND version=?').run(p.name,p.brand,p.product_type,p.ingredients,p.source_url,p.evidence_kind,p.review_status,reviewed?c.user!.id:null,reviewed?now():null,id,request.expected_version);
  if(Number(changed.changes)!==1)throw new HttpError(409,'تغير السجل؛ أعد تحميله وراجع تصحيحك قبل الحفظ');
  const after=c.db.prepare('SELECT * FROM global_products WHERE id=?').get(id) as {id:number;version:number;evidence_kind:string};
  audit(c.db,c.user!.id,'global_product_update','global_product',id,JSON.stringify({before,after,expected_version:request.expected_version,evidence_kind:p.evidence_kind,source_kind_declared:true,source_independently_verified:false,review_scope:'source_transcription_only'}));
  const origin=provenance(c.db,after);
  c.db.exec('COMMIT');
  return {id,version:after.version,review_status:p.review_status,evidence_kind:p.evidence_kind,availability:'unknown',...origin};
 }catch(e){c.db.exec('ROLLBACK');throw e;}
});
