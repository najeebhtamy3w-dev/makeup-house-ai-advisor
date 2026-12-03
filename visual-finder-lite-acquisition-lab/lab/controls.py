"""Controlled access and matching cases, reusing real source assets."""
import itertools,json
from pathlib import Path
from acquisition import *
ROOT=Path(__file__).absolute().parent.parent
OUT=ROOT/'out';media=ROOT/'media'
rows=json.loads((OUT/'observed-results.json').read_text())
good=next(r for r in rows if r['decision']=='upgrade')
urls=[r['selected_url'] for r in rows if r['selected_accessible']]
selected=(media/good['code']/'baseline.jpg').read_bytes()
full=(media/good['code']/'chosen.jpg').read_bytes()
winner=good['selected'];assert winner and winner!=good['selected_url']
binding='same-provider-photo-revision'
C=[]
def check(name,passed,extra=None):
 C.append(dict(case=name,passed=bool(passed),evidence=extra))
 assert passed,name
def rejected(name,b,links,fetch):
 out,s=choose(b,links,fetch)
 check(name,s['decision']=='keep-selected' and out==b,s)
l=Link(winner,binding,2000)
checked=[]
for status in (403,404,410,'timeout'):
 def f(u,state=status):checked.append(u);raise IOError('injected control '+str(state))
 rejected('unavailable '+str(status),selected,[l],f)
rejected('no candidate / genuine existing full',full,[],lambda _: (_ for _ in ()).throw(AssertionError('unexpected network')))
rejected('HTML served with image URL',selected,[l],lambda _:(b'<html>not an image</html>',{}))
rejected('byte cap',selected,[l],lambda _:(b'\x00'*(LIMIT+1),{}))
rejected('identical bytes with different URL',selected,[l],lambda _:(selected,{}))
a=decode(selected);b=io.BytesIO();a.resize((a.width*2,a.height*2),LANCZOS).save(b,'PNG')
rejected('thumbnail merely enlarged',selected,[l],lambda _:(b.getvalue(),{}))
# Select the most similar wrong-product pairs within category by visual appearance,
# not just obviously different examples; force them into bound candidate controls.
pick=[r for r in rows if r['decision']=='upgrade']
dist=[]
for a,b in itertools.permutations(pick,2):
 if a['group']!=b['group']:continue
 sa=(media/a['code']/'baseline.jpg').read_bytes()
 sb=(media/b['code']/'chosen.jpg').read_bytes()
 ai=decode(sa);bi=decode(sb)
 if abs((bi.width/bi.height)/(ai.width/ai.height)-1)>.024:continue
 similarity=float(np.abs(asrgb(ai.resize((32,32),LANCZOS))-asrgb(bi.resize((32,32),LANCZOS))).mean())
 if bi.width*bi.height>ai.width*ai.height*1.44:dist.append((similarity,a,b))
dupes=set();pair_count=0
for sim,s,t in sorted(dist,key=lambda v:v[0]):
 if tuple(sorted([s['code'],t['code']])) in dupes:continue
 dupes.add(tuple(sorted([s['code'],t['code']])))
 a=(media/s['code']/'baseline.jpg').read_bytes(); b=(media/t['code']/'chosen.jpg').read_bytes()
 z=compare(a,b,'same-html-image-element')
 check('different real product '+s['code']+' vs '+t['code'],z['reason']!='upgrade',z|{'preview_color_distance':sim})
 pair_count+=1
 if pair_count>=8:break
assert pair_count>=3,pair_count
base=good['selected_url']
other=next(u for u in urls if u!=base and u!=winner)
x=f'<picture><source srcset="{winner} 1600w"><img src="{base}" loading="lazy"></picture><img src="{other}">'
found=same_element_links(x,base,base)
check('picture/srcset stays bound', [l.url for l in found]==[winner])
x=f'<img src="{base}" data-original="{winner}" data-srcset="{winner} 2x">'
check('lazy same-element source', [l.url for l in same_element_links(x,base,base)]==[winner])
x=f'<meta property="og:image" content="{winner}"><script type="application/ld+json">{{"image":"{winner}"}}</script><img src="{base}"><img src="{other}" srcset="{winner} 2000w">'
check('ignore unbound OG JSON-LD and unrelated gallery images', not same_element_links(x,base,base))
x=f'<img src="{base}" srcset="https://example.org/asset.jpg 2000w, http://images.openfoodfacts.org/asset.jpg 1800w, https://127.0.0.1/asset.jpg 1700w">'
check('reject unrelated host, non-HTTPS, local URLs', not same_element_links(x,base,base))
check('no original claims for unmatched provider revision', not official_links(base,{'image_front_url':base,'images':{}}))
b,s=choose(selected,found,lambda _:(full,{}))
check('HTML control can select a legitimate original unchanged', b==full and s['decision']=='upgrade',s)
(OUT/'control-results.json').write_text(json.dumps(C,ensure_ascii=False,indent=2))
print(f'{len(C)} controls PASS; {pair_count} near-looking distinct product pairs rejected')
