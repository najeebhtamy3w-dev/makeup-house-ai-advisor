import {api} from './api.js';
import {h,fill,errorBox} from './util.js';
import {setLeaveGuard} from './leave-guard.js';
const SOURCE_KIND_AR={unverified_external_information:'مصدر خارجي غير متحقق',manufacturer_information:'معلومات الشركة المصنّعة',retailer_information:'معلومات متجر أو موزّع',crowdsourced_catalogue:'كتالوج تشاركي أو بيانات مجتمعية'};
const REVIEW_AR={reviewed:'معلومات مراجعة إداريًا',draft:'مسودات تحتاج مراجعة',rejected:'معلومات مرفوضة'};
/** Human-reviewed source transcription only: global knowledge remains separate from shop stock. */
export async function globalProductsView(root){
 const list=h('div',{}),message=h('div',{'aria-live':'polite'}),editingInfo=h('p',{'aria-live':'polite'}),preview=h('div',{}),reviewControls=h('div',{}),confirmationControls=h('div',{});
 const name=h('input',{required:true,maxlength:200}),brand=h('input',{maxlength:100}),type=h('input',{maxlength:100}),ingredients=h('textarea',{maxlength:5000}),source=h('input',{type:'url',required:true,maxlength:2000}),reviewed=h('input',{type:'checkbox'});
 const sourceKind=h('select',{},...Object.entries(SOURCE_KIND_AR).map(([value,title])=>h('option',{value},title)));
 const editReview=h('select',{},...['draft','reviewed','rejected'].map(value=>h('option',{value},REVIEW_AR[value])));
 const listReview=h('select',{onchange:async()=>{try{await draw();}catch(e){fill(message,errorBox(e.message));}}},...Object.entries(REVIEW_AR).map(([value,title])=>h('option',{value},title)));
 const confirmed=h('input',{type:'checkbox',disabled:true});
 const label=(title,input)=>h('label',{},title,input);
 let editing=null,prepared=null,pending=null,drawRevision=0;
 const status=()=>editing?editReview.value:(reviewed.checked?'reviewed':'draft');
 const snapshot=()=>JSON.stringify([editing?.id??null,editing?.version??null,name.value,brand.value,type.value,ingredients.value,source.value,sourceKind.value,status()]);
 let clean=snapshot();
 const readProduct=()=>({name:name.value,brand:brand.value,product_type:type.value,ingredients:ingredients.value,source_url:source.value,evidence_kind:sourceKind.value,review_status:status()});
 const invalidate=()=>{prepared=null;confirmed.checked=false;confirmed.disabled=true;fill(preview);};
 const renderReviewControls=()=>{fill(reviewControls,editing?label('قرار مراجعة نقل المعلومات؛ ليس اعتمادًا علميًا',editReview):label('راجعت مطابقة معلومات المنتج للمصدر؛ ليست اعتمادًا علميًا مستقلًا',reviewed));fill(confirmationControls,...(editing?[label('أؤكد التصحيح المعروض وحفظه على السجل نفسه',confirmed)]:[]));};
 const reset=()=>{form.reset();editing=null;reviewed.checked=false;sourceKind.value='unverified_external_information';editReview.value='draft';invalidate();renderReviewControls();fill(editingInfo);fill(saveButton,'حفظ معلومات المنتج العالمي');previewButton.disabled=true;clean=snapshot();};
 const discardIfNeeded=()=>snapshot()===clean||confirm('توجد تغييرات لم تحفظ. هل تريد تركها والانتقال إلى مسودة أخرى؟');
 const previewUpdate=()=>{
  if(!editing||pending||!form.reportValidity())return false;
  prepared={id:editing.id,version:editing.version,snapshot:snapshot(),product:readProduct()};confirmed.checked=false;confirmed.disabled=false;
  const p=prepared.product;fill(preview,h('div',{class:'card'},h('strong',{},'معاينة التصحيح قبل الحفظ'),h('p',{},p.name+' — '+p.brand),h('p',{},'النوع: '+p.product_type),h('p',{},'المكونات المنقولة: '+p.ingredients),h('p',{},'المصدر: '+p.source_url),h('p',{},'نوع المصدر: '+SOURCE_KIND_AR[p.evidence_kind]),h('p',{},'قرار المراجعة: '+REVIEW_AR[p.review_status]),h('p',{class:'notice warn'},'مراجعة نقل المعلومات وتصنيف المصدر لا يثبتان صحتها بصورة مستقلة أو علميًا؛ التوفر المحلي غير مؤكد.')));return true;
 };
 const previewButton=h('button',{class:'btn out',type:'button',disabled:true,onclick:previewUpdate},'معاينة التصحيح');
 const saveButton=h('button',{class:'btn',type:'submit'},'حفظ معلومات المنتج العالمي');
 const newButton=h('button',{class:'btn out',type:'button',onclick:()=>{if(!pending&&discardIfNeeded())reset();}},'مسودة جديدة');
 const form=h('form',{onsubmit:e=>{e.preventDefault();return save();}},editingInfo,label('الاسم',name),label('الماركة',brand),label('النوع',type),label('المكونات المنقولة من المصدر',ingredients),label('رابط المصدر HTTPS',source),label('نوع المصدر كما تصفه؛ ليس تحققًا مستقلاً',sourceKind),reviewControls,previewButton,preview,confirmationControls,saveButton,newButton);
 const editableFields=[name,brand,type,ingredients,source,sourceKind,reviewed,editReview];
 const lockWrite=locked=>{for(const field of editableFields)field.disabled=locked;newButton.disabled=locked;confirmed.disabled=locked||!editing||!prepared;};
 for(const field of editableFields){field.addEventListener('input',invalidate);field.addEventListener('change',invalidate);}
 function edit(p){
  if(pending||!Number.isSafeInteger(p.version)||p.version<1||!discardIfNeeded())return;
  editing={id:p.id,version:p.version};name.value=p.name??'';brand.value=p.brand??'';type.value=p.product_type??'';ingredients.value=p.ingredients??'';source.value=p.source_url??'';
  sourceKind.value=p.source_provenance_status==='manager_declared_not_independently_verified'&&SOURCE_KIND_AR[p.evidence_kind]?p.evidence_kind:'unverified_external_information';
  editReview.value=REVIEW_AR[p.review_status]?p.review_status:'draft';invalidate();renderReviewControls();previewButton.disabled=false;fill(saveButton,'حفظ التصحيح بعد التأكيد');fill(editingInfo,'تحرير السجل العالمي المحفوظ نفسه. راجع نوع المصدر والمعلومات قبل التأكيد.');fill(message);clean=snapshot();
 }
 async function draw(){
  const revision=++drawRevision,filter=listReview.value||'reviewed';const r=await api('GET','/api/intelligence/global-products'+(filter==='reviewed'?'':'?review_status='+encodeURIComponent(filter)));if(revision!==drawRevision)return;
  fill(list,...r.items.map(p=>h('div',{class:'card'},h('strong',{},p.name),h('p',{},p.brand+' — '+p.product_type),h('p',{},'نوع المصدر: '+(SOURCE_KIND_AR[p.evidence_kind]??'نوع غير متحقق')),h('p',{class:'notice warn'},p.source_provenance_status==='legacy_label_not_verified'?'تصنيف قديم غير موثق؛ لا يثبت أن المصدر رسمي أو متحقق منه.':'تصنيف أقرّه المدير؛ لم يُتحقق من المصدر بصورة مستقلة.'),h('p',{},'مراجعة نقل المعلومات فقط؛ ليست دليلًا علميًا. التوفر المحلي غير مؤكد'),h('button',{type:'button',class:'btn out',onclick:()=>edit(p),disabled:!Number.isSafeInteger(p.version)||p.version<1},'مراجعة أو تصحيح السجل'))));
 }
 async function save(){
  if(pending)return pending;if(!form.reportValidity())return false;
  if(editing&&(!prepared||prepared.id!==editing.id||prepared.version!==editing.version||prepared.snapshot!==snapshot()||!confirmed.checked)){fill(message,errorBox('عاين التصحيح الحالي وأكد حفظه صراحة؛ لم يتغير السجل.'));return false;}
  const request=editing?{method:'PUT',path:'/api/intelligence/global-products/'+editing.id,body:{confirmed:true,expected_version:editing.version,product:prepared.product}}:{method:'POST',path:'/api/intelligence/global-products',body:readProduct()};
  lockWrite(true);saveButton.disabled=true;previewButton.disabled=true;fill(message);
  pending=(async()=>{try{const r=await api(request.method,request.path,request.body);reset();fill(message,h('p',{class:'notice ok',role:'status'},r.review_status==='draft'?'حُفظت مسودة؛ لا تدخل البحث الاستشاري حتى مراجعتها.':r.review_status==='rejected'?'حُفظ قرار رفض معلومات المصدر؛ لا تدخل البحث الاستشاري.':'حُفظت معلومات المصدر المراجعة؛ التوفر المحلي غير مؤكد.'));try{await draw();}catch(e){message.append(h('p',{class:'notice warn'},'نجح الحفظ، لكن تعذر تحديث القائمة: '+e.message));}return true;}catch(e){invalidate();fill(message,errorBox(e.message));return false;}finally{pending=null;lockWrite(false);saveButton.disabled=false;previewButton.disabled=!editing;}})();return pending;
 }
 renderReviewControls();
 setLeaveGuard({isDirty:()=>snapshot()!==clean,save,discard:reset,pending:()=>pending});
 fill(root,h('h2',{},'الكتالوج العالمي'),h('p',{class:'notice info'},'مستقل عن المخزون. اختيار نوع المصدر ومراجعة نقل معلوماته لا يثبتان صحته بصورة مستقلة أو اعتماده علميًا. المسودات والمرفوضة تظهر للمدير فقط.'),form,message,label('عرض سجلات المعرفة العالمية',listReview),list);
 try{await draw();}catch(e){fill(message,errorBox(e.message));}
}
