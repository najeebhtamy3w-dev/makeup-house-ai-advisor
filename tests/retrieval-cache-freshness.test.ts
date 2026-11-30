import test from 'node:test';
import assert from 'node:assert/strict';
import {mkdtempSync,rmSync} from 'node:fs';
import {tmpdir} from 'node:os';
import {join} from 'node:path';
import {openDb,type DB} from '../server/src/db.ts';
import {bm25,ftsSearch,ftsAvailable,retrieve,resetRetrievalCache} from '../server/src/cp07/retrieve.ts';
import {understandCp07} from '../server/src/cp07/nlu.ts';

const stamp='2026-01-01';
function setup(path=':memory:'){
 const db=openDb(path);
 db.exec("INSERT INTO knowledge_topics(id,domain,title_ar,title_en) VALUES ('cache-fixture','general','محايد','neutral')");
 db.exec("INSERT INTO ingredient_knowledge(inci,names_ar,synonyms,functions,topic_id) VALUES ('fixture-inci','[]','[]','[]','cache-fixture')");
 return db;
}
function add(db:DB,id:string,text:string,state='approved',review='administrative'){
 db.prepare("INSERT INTO knowledge_claims(id,topic_id,kind,text_ar,state,review_level,origin,created_at,updated_at) VALUES (?,'cache-fixture','education',?,?,?,'manual',?,?)").run(id,text,state,review,stamp,stamp);
}
const ids=(db:DB,q:string)=>[...bm25(db,q).keys()];
const found=(db:DB,q:string)=>retrieve(db,q,understandCp07(q));

test('cache refresh preserves existing insertion order for equal lexical scores',()=>{
 const db=setup();try{add(db,'z','alpha');add(db,'a','alpha');assert.deepEqual(ids(db,'alpha'),['z','a']);resetRetrievalCache(db);assert.deepEqual(ids(db,'alpha'),['z','a']);
 }finally{db.close();}
});

test('same timestamp/count text and review edits cannot return stale cached claim content or authority',()=>{
 const db=setup();try{add(db,'a','alpha');assert.equal(found(db,'alpha')[0].claim.review_level,'administrative');
 db.prepare("UPDATE knowledge_claims SET text_ar='bravo',review_level='qualified_scientific' WHERE id='a'").run();
 assert.deepEqual(ids(db,'alpha'),[]);const current=found(db,'bravo');assert.equal(current[0].claim.text_ar,'bravo');assert.equal(current[0].claim.review_level,'qualified_scientific');
 }finally{db.close();}
});
test('same usable count/max timestamp replacement excludes rejected/superseded records in JS and FTS',()=>{
 const db=setup();try{add(db,'a','alpha');add(db,'b','bravo','rejected');add(db,'c','charlie','superseded');assert.deepEqual(ids(db,'alpha'),['a']);
 const fts=ftsAvailable(db);if(fts)assert.deepEqual([...ftsSearch(db,'alpha').keys()],['a']);
 db.exec("UPDATE knowledge_claims SET state='rejected' WHERE id='a'; UPDATE knowledge_claims SET state='approved' WHERE id='b'");
 assert.deepEqual(ids(db,'alpha'),[]);assert.deepEqual(ids(db,'bravo'),['b']);assert.deepEqual(ids(db,'charlie'),[]);
 if(fts){assert.deepEqual([...ftsSearch(db,'alpha').keys()],[]);assert.deepEqual([...ftsSearch(db,'bravo').keys()],['b']);assert.deepEqual([...ftsSearch(db,'charlie').keys()],[]);}
 assert.ok(found(db,'alpha').every(h=>h.claim.id!=='a'));
 }finally{db.close();}
});
test('topic titles and ingredient aliases invalidate lexical text without editing a claim',()=>{
 const db=setup();try{add(db,'a','neutral');assert.deepEqual(ids(db,'newtopicword'),[]);assert.deepEqual(ids(db,'newaliasword'),[]);
 db.prepare("UPDATE knowledge_topics SET title_en='newtopicword' WHERE id='cache-fixture'").run();assert.deepEqual(ids(db,'newtopicword'),['a']);
 db.prepare("UPDATE ingredient_knowledge SET synonyms='[\"newaliasword\"]' WHERE inci='fixture-inci'").run();assert.deepEqual(ids(db,'newaliasword'),['a']);
 if(ftsAvailable(db)){assert.deepEqual([...ftsSearch(db,'newaliasword').keys()],['a']);db.prepare("UPDATE ingredient_knowledge SET synonyms='[\"replacementalias\"]' WHERE inci='fixture-inci'").run();assert.deepEqual([...ftsSearch(db,'newaliasword').keys()],[]);assert.deepEqual([...ftsSearch(db,'replacementalias').keys()],['a']);}
 }finally{db.close();}
});
test('explicit retrieval reset cannot leave equal-row-count FTS content stale',()=>{
 const db=setup();try{if(!ftsAvailable(db))return;add(db,'a','alpha');assert.deepEqual([...ftsSearch(db,'alpha').keys()],['a']);
 db.prepare("UPDATE knowledge_claims SET text_ar='bravo' WHERE id='a'").run();resetRetrievalCache(db);
 assert.deepEqual([...ftsSearch(db,'alpha').keys()],[]);assert.deepEqual([...ftsSearch(db,'bravo').keys()],['a']);
 }finally{db.close();}
});
test('external connection commits are visible even when this connection total_changes is unchanged',()=>{
 const folder=mkdtempSync(join(tmpdir(),'mh-retrieval-cache-'));const path=join(folder,'fixture.sqlite');const db=setup(path),external=openDb(path);
 try{add(db,'a','alpha');assert.deepEqual(ids(db,'alpha'),['a']);const before=db.prepare('SELECT total_changes() n').get()!.n;
 external.prepare("UPDATE knowledge_claims SET text_ar='externalword' WHERE id='a'").run();assert.equal(db.prepare('SELECT total_changes() n').get()!.n,before);
 assert.deepEqual(ids(db,'alpha'),[]);assert.deepEqual(ids(db,'externalword'),['a']);
 }finally{external.close();db.close();rmSync(folder,{recursive:true,force:true});}
});
test('rollback after rebuilding indexes cannot keep uncommitted claim or FTS data',()=>{
 const db=setup();try{add(db,'a','alpha');assert.deepEqual(ids(db,'alpha'),['a']);const fts=ftsAvailable(db);if(fts)assert.deepEqual([...ftsSearch(db,'alpha').keys()],['a']);
 db.exec('BEGIN');db.prepare("UPDATE knowledge_claims SET text_ar='temporaryword' WHERE id='a'").run();assert.deepEqual(ids(db,'temporaryword'),['a']);if(fts)assert.deepEqual([...ftsSearch(db,'temporaryword').keys()],['a']);db.exec('ROLLBACK');
 assert.deepEqual(ids(db,'temporaryword'),[]);assert.deepEqual(ids(db,'alpha'),['a']);if(fts){assert.deepEqual([...ftsSearch(db,'temporaryword').keys()],[]);assert.deepEqual([...ftsSearch(db,'alpha').keys()],['a']);}
 }finally{db.close();}
});
test('FTS creation inside rolled-back transaction is rebuilt after its temp table disappears',()=>{
 const db=setup();try{if(!ftsAvailable(db))return;add(db,'a','alpha');db.exec('BEGIN');assert.deepEqual([...ftsSearch(db,'alpha').keys()],['a']);db.exec('ROLLBACK');assert.deepEqual([...ftsSearch(db,'alpha').keys()],['a']);
 }finally{db.close();}
});
