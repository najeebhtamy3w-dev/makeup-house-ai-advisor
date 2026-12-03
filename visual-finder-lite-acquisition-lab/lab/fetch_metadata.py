"""Optional refresh. Evidence ZIP includes frozen metadata; use that to replicate the sample."""
import concurrent.futures as ex,json,pathlib,urllib.request as h,urllib.parse as p
root=pathlib.Path(__file__).absolute().parent.parent
def job(t):
 u='https://world.openbeautyfacts.org/api/v2/search?'+p.urlencode({'page_size':65,'fields':'code,product_name,brands,image_front_url,images,categories_tags','categories_tags_en':t})
 q=h.Request(u,headers={'User-Agent':'MakeupHouse-Acquisition-Lab/1.0 (public catalogue research; GitHub najeebhtamy3w-dev)'})
 with h.urlopen(q,timeout=15) as r:
  dat=r.read(1_800_001)
 if len(dat)>1_800_000:raise ValueError('metadata budget reached')
 d=json.loads(dat); assert d.get('products'),t
 (root/('metadata-'+t+'.json')).write_bytes(dat)
with ex.ThreadPoolExecutor(max_workers=3) as workers:list(workers.map(job,('face-creams','shampoos','lipsticks','perfumes','deodorants')))
