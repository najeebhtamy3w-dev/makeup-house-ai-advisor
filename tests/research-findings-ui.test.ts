/** UI/API adapters test explicit source reading, not model or scientific acceptance. */
import test from 'node:test';import assert from 'node:assert/strict';import {readFileSync} from 'node:fs';import vm from 'node:vm';
class E{children:any[];disabled=false;constructor(public tag:string,public props:any={},...children:any[]){this.children=children.flat(Infinity);}replaceChildren(...kids:any[]){this.children=kids.flat(Infinity);}}
const walk=(v:any):E[]=>v instanceof E?[v,...v.children.flatMap(walk)]:[];
const text=(v:any):string=>v instanceof E?v.children.map(text).join(' '):String(v??'');
function panel(reply:any, overrides:Record<string,unknown>={}){const calls:any[]=[];const ctx:any={api:async(...args:any[])=>{calls.push(args);if(reply instanceof Error)throw reply;return reply;},h:(...args:any[])=>new E(args[0],args[1],...args.slice(2)),fill:(node:E,...kids:any[])=>node.replaceChildren(...kids)};vm.runInNewContext(readFileSync(new URL('../web/js/research-findings-panel.js',import.meta.url),'utf8').replace(/^import .*;\n/gm,'').replace('export function','function')+'\nthis.render=researchPublication;',ctx);const root=ctx.render({pmid:'12345',doi:'10.1000/test',title:'Fixture paper',url:'https://pubmed.ncbi.nlm.nih.gov/12345/',indexes:['pubmed'],...overrides});return{root,calls,button:walk(root).find(e=>e.tag==='button')!};}
test('licensed source panel fetches only after click and labels offline text as unreviewed data',async()=>{
 const p=panel({status:'ok',cached:true,document:{pmid:'12345',title:'Fixture paper',abstract:'<script>untrusted source text</script>',author_attribution:'Example authors',license_id:'CC-BY',license_url:'https://creativecommons.org/licenses/by/4.0/',source_url:'https://europepmc.org/articles/PMC9',retrieved_at:'2026-11-29'},warnings:[]});
 assert.equal(p.calls.length,0);await p.button.props.onclick();assert.equal(p.calls.length,1);assert.equal(p.calls[0][1],'/api/intelligence/research/findings');assert.equal(JSON.stringify(p.calls[0][2]),JSON.stringify({pmid:'12345',doi:'10.1000/test'}));assert.match(text(p.root),/ليس توصية أو اعتمادًا علميًا/);assert.match(text(p.root),/نسخة محلية محفوظة/);assert.match(text(p.root),/Example authors/);assert.ok(!walk(p.root).some(e=>e.tag==='script'));assert.ok(text(p.root).includes('<script>untrusted source text</script>'));assert.equal(p.button.disabled,false);
});
test('blocked, missing and mismatched source text cannot be displayed as a licensed abstract',async()=>{
 for(const result of [{status:'integrity_review_required',document:{abstract:'DO_NOT_SHOW'}},{status:'ok',document:{pmid:'999',abstract:'DO_NOT_SHOW'}},{status:'ok',document:null},new Error('network')]){const p=panel(result);await p.button.props.onclick();assert.ok(!text(p.root).includes('DO_NOT_SHOW'));assert.equal(p.button.disabled,false);}
});

test('conflicted or missing publication identity blocks source retrieval before any request',async()=>{
 for(const overrides of [{metadata_conflicts:['DOI differs between indexes']},{pmid:null}]){const p=panel({status:'ok'},overrides);assert.equal(p.button.disabled,true);await p.button.props.onclick();assert.equal(p.calls.length,0);}
});
