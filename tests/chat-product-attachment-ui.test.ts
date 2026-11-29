/** Attachment UI contract tests with image/DOM adapters; real storage validation is tested separately. Not OCR/VLM acceptance. */
import {test} from 'node:test';import assert from 'node:assert/strict';import {readFileSync} from 'node:fs';import vm from 'node:vm';import {webcrypto} from 'node:crypto';
class E {children:any[];value='';checked=false;disabled=false;files:any;isConnected=true;listeners:Record<string,Function>={};removed=false;constructor(public tag:string,public props:any={},...children:any[]){this.children=children.flat(Infinity).filter(x=>x!=null&&x!==false);if(props?.value)this.value=props.value;}append(...x:any[]){this.children.push(...x.flat(Infinity));}replaceChildren(...x:any[]){this.children=x.flat(Infinity).filter(x=>x!=null&&x!==false);}addEventListener(n:string,f:Function){this.listeners[n]=f;}remove(){this.removed=true;}click(){}}
const walk=(e:any):E[]=>e instanceof E?[e,...e.children.flatMap(walk)]:[];const text=(e:any):string=>e instanceof E?e.children.map(text).join(' '):Array.isArray(e)?e.map(text).join(' '):String(e??'');
function harness(role='manager',ocr:any=undefined,vision:any=undefined) {const calls:any[]=[],callbacks:any[]=[],body=new E('body');const context:any={String,Array,Set,Math,Number,getToken:()=> 'synthetic-contract-token',URL:{createObjectURL:()=> 'blob:synthetic',revokeObjectURL(){}},crypto:webcrypto,Blob,
  api:async(method:string,path:string,payload:any,opts:any)=>{calls.push({method,path,payload,opts});if(path==='/api/auth/me')return{user:{role}};if(path.endsWith('/inspect-image'))return{width:100,height:100,size:64,capabilities:{ocr:false,visual_understanding:false}};if(path.includes('/identity/barcode/'))return{matches:[],note:'local-only'};if(path.endsWith('/preview'))return{draft:payload,duplicate:[],missing_information:['source'],note:'unreviewed'};if(path.endsWith('/confirm'))return{id:42,verification:'review'};if(path.endsWith('/images'))return{product_id:42,images:[{id:6}],name:'synthetic product'};throw Error('unexpected '+path);},
  h:(tag:string,props:any,...kids:any[])=>new E(tag,props??{},...kids),fill:(e:E,...xs:any[])=>e.replaceChildren(...xs),field:(label:string,input:E)=>new E('label',{},label,input),select:(options:any[],value:string,props:any)=>{const e=new E('select',props,...options.map(x=>new E('option',{value:x[0]},x[1])));e.value=value;return e;},processImage:async(file:any)=>{calls.push({method:'IMAGE_PROCESS',size:file.size});return{blob:new Blob(['synthetic'],{type:'image/jpeg'})};},uploadImage:async(id:number,photo:any)=>{calls.push({method:'UPLOAD',id,photo});return{id:6};},authImg:(path:string,alt:string)=>new E('img',{src:path,alt}),document:{body},window:{MHProductOCR:ocr,MHLocalAI:vision,addEventListener(){},removeEventListener(){}}};vm.runInNewContext(readFileSync(new URL('../web/js/chat-product-attachment.js',import.meta.url),'utf8').replace(/^import .*;\n/gm,'').replace(/export /g,'')+'\nthis.open=openChatProductAttachment;this.contextText=attachmentConsultationText;this.decode=detectAttachmentBarcodes;',context);return{context,calls,callbacks,body,find:(id:string)=>walk(body).find(x=>x.props.id===id)!,button:(label:string)=>walk(body).find(x=>x.tag==='button'&&text(x)===label)!};}
const tick=()=>new Promise(r=>setTimeout(r,0));
test('attachment intake labels absent OCR/VLM and supports JPEG/PNG camera/files',async()=>{const h=harness();await h.context.open();assert.match(text(h.body),/لا يوجد OCR أو نموذج فهم صور مفعّل/);assert.match(text(h.body),/لا تُرسل الصورة إلى خدمة خارجية/);const files=walk(h.body).filter(x=>x.tag==='input'&&x.props.type==='file');assert.equal(files.length,2);assert.ok(files.every(x=>x.props.accept==='image/jpeg,image/png'));assert.equal(files[0].props.capture,'environment');assert.equal(h.calls.filter(x=>x.method==='POST').length,0);});
test('employee can inspect local photo and lookup barcode but cannot confirm/write a product',async()=>{const h=harness('staff');await h.context.open();const camera=walk(h.body).find(x=>x.props.capture==='environment')!;await camera.props.onchange({target:{files:[{type:'image/jpeg',size:60}]}});await tick();const inspect=h.calls.find(x=>x.path==='/api/intelligence/attachments/inspect-image');assert.ok(inspect);assert.equal(inspect.opts.raw,true);assert.ok(inspect.payload instanceof Blob);assert.equal(walk(h.body).filter(x=>x.props.id==='chat-draft-confirm').length,0);assert.ok(!h.calls.some(x=>x.path?.endsWith('/confirm')||x.method==='UPLOAD'));h.find('chat-product-barcode').value='6291041500213';await h.button('بحث الكود محليًا').props.onclick();await tick();assert.ok(h.calls.some(x=>x.path==='/api/intelligence/identity/barcode/6291041500213'));});
test('invalid or oversized source photo is rejected before any inspection/upload',async()=>{for(const file of [{type:'text/html',size:5},{type:'image/jpeg',size:26*1024*1024}]){const h=harness();await h.context.open();const camera=walk(h.body).find(x=>x.props.capture==='environment')!;await camera.props.onchange({target:{files:[file]}});await tick();assert.ok(!h.calls.some(x=>x.method==='IMAGE_PROCESS'||x.path?.endsWith('/inspect-image')||x.method==='UPLOAD'));}});
test('manager save requires preview and checked human confirmation then stores actual image',async()=>{const h=harness();await h.context.open();h.find('chat-product-name').value='synthetic product';h.find('chat-product-inci').value='Aqua, Glycerin';const camera=walk(h.body).find(x=>x.props.capture==='environment')!;await camera.props.onchange({target:{files:[{type:'image/jpeg',size:60}]}});await tick();await h.button('حفظ المسودة والصورة بعد التأكيد').props.onclick();await tick();assert.ok(!h.calls.some(x=>x.path?.endsWith('/confirm')));await h.button('معاينة مسودة المعلومات').props.onclick();await tick();assert.ok(h.calls.some(x=>x.path?.endsWith('/preview')));assert.ok(!h.calls.some(x=>x.path?.endsWith('/confirm')));h.find('chat-draft-confirm').checked=true;await h.button('حفظ المسودة والصورة بعد التأكيد').props.onclick();await tick();const confirm=h.calls.find(x=>x.path?.endsWith('/confirm'));assert.equal(confirm.payload.confirmed,true);assert.equal(confirm.payload.draft.name,'synthetic product');assert.ok(h.calls.some(x=>x.method==='UPLOAD'&&x.id===42));assert.ok(walk(h.body).some(x=>x.tag==='img'&&x.props.src==='/api/images/6?size=thumb'));});
test('using manual information pre-fills consultation only; never implies image interpretation or persists automatically',async()=>{const h=harness('staff');await h.context.open({onContext:(value:string)=>h.callbacks.push(value)});h.find('chat-product-name').value='اسم من العبوة';h.find('chat-product-inci').value='Aqua';h.button('استخدام المعلومات في السؤال').props.onclick();assert.equal(h.callbacks.length,1);assert.match(h.callbacks[0],/ليست نتيجة تعرف بصري/);assert.match(h.callbacks[0],/لا تفترض التركيز أو pH/);assert.ok(!h.calls.some(x=>x.method==='POST'));});
test('oversized consultation context is rejected rather than silently truncating the INCI list',async()=>{const h=harness('staff');await h.context.open({onContext:(value:string)=>h.callbacks.push(value)});h.find('chat-product-name').value='name';h.find('chat-product-inci').value='Aqua, '.repeat(500);h.button('استخدام المعلومات في السؤال').props.onclick();assert.equal(h.callbacks.length,0);assert.match(text(h.body),/لم تُختصر أو تُرسل خفية/);});
test('unsupported barcode decoder returns no claimed recognition',async()=>{const h=harness();const result=await h.context.decode(new Blob(['synthetic']));assert.equal(result.supported,false);assert.equal(result.codes.length,0);});

test('OCR candidate remains separate until employee explicitly transfers reviewed text',async()=>{
 const seen:any[]=[];const h=harness('staff',{available:true,recognize:async(blob:Blob,token:string)=>{seen.push(blob);return{text:'Aqua, Glycerin',ocr:true,vision:false,mean_confidence:91};},cancel:async()=>{}});
 await h.context.open();assert.match(text(h.body),/ليس فهمًا بصريًا توليديًا/);
 const camera=walk(h.body).find(x=>x.tag==='input'&&x.props.capture==='environment')!;
 await camera.props.onchange({target:{files:[{type:'image/jpeg',size:100}]}});
 await h.button('قراءة نص العبوة محليًا').props.onclick();
 assert.equal(seen.length,1);assert.equal(h.find('chat-product-inci').value,'');
 assert.equal(h.calls.filter(x=>x.path?.endsWith('/confirm')).length,0);
 h.button('راجعت النص: نقله إلى حقل INCI').props.onclick();
 assert.equal(h.find('chat-product-inci').value,'Aqua, Glycerin');
 assert.match(text(h.body),/لا تثبت هوية المنتج أو أصالته/);
});

test('visual observations stay unvalidated and do not auto-fill or save product facts',async()=>{
 const seen:any[]=[];const adapter={describeImage:async(blob:Blob)=>{seen.push(blob);return{vision:true,image_tokens:234,finish_reason:'stop',text:'اسم مرئي تجريبي',validated:false};}};
 const h=harness('manager',undefined,adapter);await h.context.open();
 const camera=walk(h.body).find(x=>x.tag==='input'&&x.props.capture==='environment')!;
 await camera.props.onchange({target:{files:[{type:'image/jpeg',size:100}]}});
 await h.button('وصف بصري تجريبي محلي').props.onclick();assert.equal(seen.length,1);
 assert.match(text(h.body),/ملاحظات بصرية تجريبية غير متحققة/);assert.match(text(h.body),/اسم مرئي تجريبي/);
 assert.equal(h.find('chat-product-name').value,'');assert.equal(h.find('chat-product-inci').value,'');
 assert.equal(h.calls.filter(x=>x.path?.endsWith('/confirm')).length,0);
 const staff=harness('staff',undefined,adapter);await staff.context.open();assert.equal(staff.button('وصف بصري تجريبي محلي'),undefined);
});

test('a second photographed product starts fresh and cannot reuse a saved product or skip its image',async()=>{
 const h=harness();let id=41;
 const api=h.context.api;h.context.api=async(method:string,path:string,payload:any,opts:any)=>path.endsWith('/confirm')?(h.calls.push({method,path,payload,opts}),{id:++id,verification:'review'}):api(method,path,payload,opts);
 await h.context.open();const camera=walk(h.body).find(x=>x.props.capture==='environment')!;
 await camera.props.onchange({target:{files:[{type:'image/jpeg',size:60}]}});h.find('chat-product-name').value='first';
 await h.button('معاينة مسودة المعلومات').props.onclick();h.find('chat-draft-confirm').checked=true;await h.button('حفظ المسودة والصورة بعد التأكيد').props.onclick();
 assert.equal(h.find('chat-product-name').disabled,true);
 await camera.props.onchange({target:{files:[{type:'image/jpeg',size:61}]}});
 assert.equal(h.find('chat-product-name').disabled,false);assert.equal(h.find('chat-product-name').value,'');assert.equal(h.find('chat-draft-confirm').checked,false);
 h.find('chat-product-name').value='second';await h.button('معاينة مسودة المعلومات').props.onclick();h.find('chat-draft-confirm').checked=true;await h.button('حفظ المسودة والصورة بعد التأكيد').props.onclick();
 const writes=h.calls.filter(x=>x.path?.endsWith('/confirm'));assert.equal(writes.length,2);assert.notEqual(writes[0].payload.client_ref,writes[1].payload.client_ref);assert.deepEqual(writes.map(x=>x.payload.draft.name),['first','second']);assert.deepEqual(h.calls.filter(x=>x.method==='UPLOAD').map(x=>x.id),[42,43]);
});

test('chat onboarding persists two separately confirmed products and images through real API/DB; upload retry is idempotent',async()=>{
 const {boot}=await import('./helpers.ts');const t=await boot();
 try{
  const h=harness();const bytes=Buffer.alloc(32);Buffer.from([0x89,0x50,0x4e,0x47,0x0d,0x0a,0x1a,0x0a]).copy(bytes);bytes.writeUInt32BE(2,16);bytes.writeUInt32BE(2,20);
  h.context.processImage=async()=>({blob:new Blob([bytes],{type:'image/png'})});
  h.context.api=async(method:string,path:string,payload:any,opts:any)=>{
   const r=await t.call(method,path,{token:t.manager,...(opts?.raw?{raw:Buffer.from(await payload.arrayBuffer())}:{body:payload})});
   if(r.status>=400)throw Error(r.json.error??'API failure');return r.json;
  };
  let rejectUpload=true;const uploadedTo:number[]=[];
  h.context.uploadImage=async(id:number,photo:any)=>{
   if(rejectUpload){rejectUpload=false;throw Error('synthetic interrupted image upload');}
   const r=await t.call('POST',`/api/products/${id}/images?origin=camera&kind=front`,{token:t.manager,raw:Buffer.from(await photo.blob.arrayBuffer())});assert.equal(r.status,200);uploadedTo.push(id);return r.json;
  };
  await h.context.open();const camera=walk(h.body).find(x=>x.props.capture==='environment')!;
  await camera.props.onchange({target:{files:[{type:'image/png',size:32}]}});h.find('chat-product-name').value='منتج أول اصطناعي';
  await h.button('معاينة مسودة المعلومات').props.onclick();h.find('chat-draft-confirm').checked=true;await h.button('حفظ المسودة والصورة بعد التأكيد').props.onclick();
  assert.equal((t.db.prepare('SELECT count(*) n FROM products').get() as {n:number}).n,1);assert.equal((t.db.prepare('SELECT count(*) n FROM product_images').get() as {n:number}).n,0);
  await camera.props.onchange({target:{files:[{type:'image/png',size:33}]}});
  assert.equal(h.find('chat-product-name').value,'منتج أول اصطناعي');assert.equal(h.find('chat-product-name').disabled,true);assert.equal(h.find('chat-draft-confirm').checked,false);
  await h.button('حفظ المسودة والصورة بعد التأكيد').props.onclick();assert.equal(uploadedTo.length,0,'replacement image needs new preview and confirmation');
  await h.button('معاينة مسودة المعلومات').props.onclick();h.find('chat-draft-confirm').checked=true;
  await h.button('حفظ المسودة والصورة بعد التأكيد').props.onclick();assert.equal((t.db.prepare('SELECT count(*) n FROM products').get() as {n:number}).n,1);
  await camera.props.onchange({target:{files:[{type:'image/png',size:32}]}});assert.equal(h.find('chat-product-name').value,'');h.find('chat-product-name').value='منتج ثان اصطناعي';
  await h.button('حفظ المسودة والصورة بعد التأكيد').props.onclick();assert.equal((t.db.prepare('SELECT count(*) n FROM products').get() as {n:number}).n,1,'a new image never authorizes a new write without preview+confirmation');
  await h.button('معاينة مسودة المعلومات').props.onclick();h.find('chat-draft-confirm').checked=true;await h.button('حفظ المسودة والصورة بعد التأكيد').props.onclick();
  const rows=t.db.prepare('SELECT p.id,p.name,count(i.id) image_count FROM products p LEFT JOIN product_images i ON i.product_id=p.id GROUP BY p.id ORDER BY p.id').all() as {id:number;name:string;image_count:number}[];
  assert.deepEqual(rows.map(r=>[r.name,r.image_count]),[['منتج أول اصطناعي',1],['منتج ثان اصطناعي',1]]);assert.deepEqual(uploadedTo,rows.map(r=>r.id));
  assert.equal((t.db.prepare("SELECT count(*) n FROM audit_log WHERE action='confirmed_attachment_draft'").get() as {n:number}).n,2);
  h.button('إضافة منتج آخر').props.onclick();assert.equal(h.find('chat-product-name').value,'');assert.equal(h.find('chat-product-name').disabled,false);assert.equal(h.find('chat-draft-confirm').checked,false);assert.equal((t.db.prepare('SELECT count(*) n FROM products').get() as {n:number}).n,2);
 }finally{await t.close();}
});
