// Explicit licensed source reading. No auto-fetch, claim approval or consultation mutation.
import { api } from './api.js';
import { h, fill } from './util.js';
const STATUS = {
 disabled: 'البحث الخارجي غير مفعّل.', offline: 'لا اتصال ولا نسخة محلية صالحة لهذا الملخص.',
 invalid_identity: 'معرّف المرجع غير صالح.', identity_mismatch: 'تعارض في هوية المرجع؛ لم يُعرض النص.',
 license_not_supported: 'لم يثبت ترخيص يسمح بإعادة استخدام النص هنا.', integrity_review_required: 'توجد علامة نزاهة أو تعارض يستلزم المراجعة؛ النص محجوب.',
 not_open_access: 'لا يتوفر نص مفتوح مؤهل للاسترجاع.', abstract_unavailable: 'لم يتوفر ملخص صالح للاسترجاع.',
 cache_invalid: 'النسخة المحلية غير متحققة؛ لم تُستخدم.', rate_limited: 'بلغ البحث حد الطلبات؛ حاول لاحقًا.',
 cancelled_or_deadline: 'توقف الاسترجاع أو انتهت مهلته.', failed: 'تعذر استرجاع الملخص دون تغيير جواب المستشار.'
};
export function researchPublication(item) {
 const output = h('div', { class: 'tiny', 'aria-live': 'polite' });
 const identityConflict = Array.isArray(item.metadata_conflicts) && item.metadata_conflicts.length > 0;
 const permitted = /^\d{1,12}$/.test(item.pmid ?? '') && !identityConflict;
 let running = false;
 const button = h('button', { type: 'button', class: 'btn sm out', onclick: async () => {
  if (!permitted || running) return;
  running = true; button.disabled = true; fill(output, 'جارٍ التحقق من هوية المرجع وترخيصه…');
  try {
   const result = await api('POST', '/api/intelligence/research/findings', { pmid: item.pmid, ...(item.doi ? { doi: item.doi } : {}) });
   const doc = result.document;
   if (result.status !== 'ok' || !doc || doc.pmid !== item.pmid || typeof doc.abstract !== 'string') {
    fill(output, h('p', { class: 'notice warn' }, STATUS[result.status] ?? 'لم يتوفر ملخص متحقق الهوية والترخيص.')); return;
   }
   fill(output,
    h('p', { class: 'notice warn' }, 'نص مصدر غير مراجع؛ ليس توصية أو اعتمادًا علميًا، ولم يُستخدم لتغيير جواب المستشار.'),
    h('p', {}, doc.title), h('p', { class: 'muted' }, doc.author_attribution),
    h('p', { dir: 'auto' }, doc.abstract),
    h('p', { class: 'muted' }, `الترخيص: ${doc.license_id} — ${doc.license_url}`),
    h('p', { class: 'muted' }, `المصدر: ${doc.source_url}`),
    h('p', { class: 'muted' }, `تاريخ الاسترجاع: ${doc.retrieved_at}${result.cached ? ' — نسخة محلية محفوظة' : ''}`),
    (result.warnings ?? []).map(w => h('p', { class: 'muted' }, w)));
  } catch { fill(output, h('p', { class: 'notice warn' }, STATUS.failed)); }
  finally { running = false; button.disabled = !permitted; }
 } }, 'عرض ملخص مرخّص');
 button.disabled = !permitted;
 if (identityConflict) fill(output, h('p', { class: 'notice warn' }, STATUS.identity_mismatch));
 return h('div', { class: 'research-publication' }, h('p', {}, h('a', { href: item.url, target: '_blank', rel: 'noopener noreferrer' }, item.title), ' — ' + (item.indexes ?? []).join(' / ') + ' — غير مراجع'), button, output);
}
