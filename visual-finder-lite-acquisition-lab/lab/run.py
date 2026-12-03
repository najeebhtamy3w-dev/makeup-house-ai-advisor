import concurrent.futures as cf,csv,hashlib,io,json,os,pathlib,re,resource,statistics,time,urllib.request
from urllib.parse import urlsplit
from acquisition import *
ROOT=pathlib.Path(__file__).absolute().parent.parent
MEDIA=ROOT/'media'; OUT=ROOT/'out'
UA='MakeupHouse-Acquisition-Lab/1.0 (public catalogue research; GitHub najeebhtamy3w-dev)'
def sha(b):return hashlib.sha256(b).hexdigest()
class RestrictedRedirect(urllib.request.HTTPRedirectHandler):
 def redirect_request(self,req,fp,code,msg,headers,newurl):
  if not public_media(newurl):raise ValueError('redirect-outside-documented-media')
  return super().redirect_request(req,fp,code,msg,headers,newurl)
OP=urllib.request.build_opener(RestrictedRedirect())
def fetch(url):
 if not public_media(url):raise ValueError('unapproved-host')
 t=time.perf_counter()
 req=urllib.request.Request(url,headers={'User-Agent':UA,'Accept':'image/jpeg,image/png,image/webp'})
 with OP.open(req,timeout=9) as r:
  if not public_media(r.geturl()):raise ValueError('unapproved-final-host')
  if not r.headers.get_content_type().startswith('image/'):raise ValueError('non-image response')
  if int(r.headers.get('Content-Length') or 0)>LIMIT:raise ValueError('declared bytes over limit')
  b=r.read(LIMIT+1)
  if len(b)>LIMIT:raise ValueError('actual bytes over limit')
 return b,{'download_ms':round((time.perf_counter()-t)*1000,1),'bytes':len(b)}
groups=[('skin','face-creams'),('hair','shampoos'),('makeup','lipsticks'),('fragrance','perfumes'),('care','deodorants')]
seen=set()
picks=[]
for group,tag in groups:
 source=json.loads((ROOT/f'metadata-{tag}.json').read_text())
 shortlist=[]
 for p in source['products']:
  name=p.get('product_name','').strip();code=str(p.get('code',''));url=p.get('image_front_url','')
  if not name or not code.isdigit() or code in seen or not public_media(url) or not FRONT.search(url):continue
  if re.search(r'dog|puppy|toddler|sephora.*tester|^test$', name,re.I):continue
  m=FRONT.search(url);info=(p.get('images') or {}).get(m[1],{});sz=info.get('sizes',{});o=sz.get('full',{})
  if str(info.get('rev'))!=m[2] or not {'200','400','full'}<=sz.keys():continue
  if not 800<=max(o.get('w',0),o.get('h',0))<=4080 or o.get('w',0)*o.get('h',0)>12_000_000:continue
  if min(o.get('w',0),o.get('h',0))<250:continue
  shortlist.append(p)
 shortlist.sort(key=lambda p:sha((group+':v36:'+p['code']).encode()))
 for i,p in enumerate(shortlist[:8]):
  seen.add(p['code'])
  u=p['image_front_url'];m=FRONT.search(u)
  chosen='full' if i==0 else '200' if i%2 else '400'
  u=u[:m.start()]+'/'+m[1]+'.'+m[2]+'.'+chosen+'.jpg'
  picks.append((group,i,p,u,chosen))
assert len(picks)==40,len(picks)
def record(args):
 group,i,p,selected,chosen=args
 code=p['code']; name=p['product_name']; path=MEDIA/code;path.mkdir(exist_ok=True)
 r=dict(group=group,code=code,name=name,brand=p.get('brands',''),selected_url=selected,
    product_url='https://world.openbeautyfacts.org/product/'+code,baseline_kind=chosen,
    protocol='observed public chosen src; not a measured phone download',
    selected_accessible=False,reference_accessible_with_budget=False,decision='baseline-unavailable')
 try:
  selected_bytes,sample_fetch=fetch(selected);a=decode(selected_bytes)
  (path/'baseline.jpg').write_bytes(selected_bytes)
  r.update(selected_accessible=True,baseline_size=list(a.size),baseline_bytes=len(selected_bytes),baseline_sha256=sha(selected_bytes),baseline_network_ms=sample_fetch['download_ms'])
 except Exception as e:return r|{'reason':str(e)[:160]}
 links=official_links(selected,p);r['candidate_links']=[c.url for c in links]
 samples={}
 def cached_capture(url):
  b,metric=fetch(url)
  candidate=decode(b)
  samples[url]=(b,metric,candidate.size)
  return b,metric
 start=time.perf_counter();thread0=time.thread_time()
 winner,ver=choose(selected_bytes,links,cached_capture)
 r.update(ver,extra_wall_ms=round((time.perf_counter()-start)*1000,1),cpu_ms=round((time.thread_time()-thread0)*1000,1),
  successful_fetch_bytes=sum(meta['bytes'] for _,meta,_ in samples.values()))
 delivered=[(u,meta,size) for u,(_,meta,size) in samples.items()]
 r['available_candidates']=delivered
 r['reference_accessible_with_budget']=any(size[0]*size[1]>=a.width*a.height*1.44 for _,_,size in delivered)
 r['chosen_sha256']=sha(winner);r['chosen_bytes']=len(winner);r['chosen_size']=list(decode(winner).size)
 (path/'chosen.jpg').write_bytes(winner)
 if ver['selected'] is not None:assert sha(winner)==sha(samples[ver['selected']][0])
 else:assert winner==selected_bytes
 for j,(u,(b,metric,size)) in enumerate(samples.items()):
  (path/f'candidate-{j}.jpg').write_bytes(b)
 return r
# Sequential probes within each choice; limited parallelism across unrelated products for source courtesy.
with cf.ThreadPoolExecutor(max_workers=3) as e: rows=list(e.map(record,picks))
(OUT/'observed-results.json').write_text(json.dumps(rows,ensure_ascii=False,indent=2))
def percentile(a,p):return round(float(np.percentile(a,p)),2) if a else None
ok=[r for r in rows if r['selected_accessible']]; measured=[r for r in ok if r['baseline_kind']!='full']; win=[r for r in ok if r['decision']=='upgrade']; access=[r for r in ok if r['reference_accessible_with_budget']]
s=dict(planned=len(rows),baseline_accessible=len(ok),upgrades=len(win),higher_resolution_variants_accessible=len(access),
 already_full=sum(r['baseline_kind']=='full' for r in ok),byte_identical_selected_fallback=sum(r['chosen_sha256']==r['baseline_sha256'] for r in ok if r['decision']!='upgrade'),
 all_cases_rate=len(win)/len(rows),available_rate=len(win)/max(len(access),1),
 extra_wall_p50_ms=percentile([r['extra_wall_ms'] for r in measured],50),extra_wall_p95_ms=percentile([r['extra_wall_ms'] for r in measured],95),
 worker_cpu_p50_ms=percentile([r['cpu_ms'] for r in measured],50),worker_cpu_p95_ms=percentile([r['cpu_ms'] for r in measured],95),
 additional_successful_response_bytes_p50=percentile([r['successful_fetch_bytes'] for r in measured],50),
 additional_successful_response_bytes_p95=percentile([r['successful_fetch_bytes'] for r in measured],95),
 output_size_multiple_p50=percentile([r['chosen_bytes']/r['baseline_bytes'] for r in win],50),
 output_size_multiple_p95=percentile([r['chosen_bytes']/r['baseline_bytes'] for r in win],95),
 output_long_edge_p50=percentile([max(r['chosen_size']) for r in win],50),
 baseline_long_edge_p50_of_upgrades=percentile([max(r['baseline_size']) for r in win],50),
 process_peak_rss_KiB_parallel=resource.getrusage(resource.RUSAGE_SELF).ru_maxrss,
 group_counts={g:{'total':sum(r['group']==g for r in rows),'upgraded':sum(r['group']==g for r in win)} for g,_ in groups})
(OUT/'metrics.json').write_text(json.dumps(s,ensure_ascii=False,indent=2));print(json.dumps(s,indent=2),flush=True)
