"""Standalone V3.6 acquisition lab. No application or workbook I/O."""
from dataclasses import dataclass
from html.parser import HTMLParser
import io,re
from urllib.parse import urljoin,urlsplit
import numpy as np
from PIL import Image,ImageOps,ImageCms
Image.MAX_IMAGE_PIXELS=12_000_000
MEDIA_HOSTS={'images.openbeautyfacts.org','images.openfoodfacts.org'}
LIMIT=2_000_000
FRONT=re.compile(r'/(front(?:_[a-z]{2,3})?)\.(\d+)\.(100|200|400|full)\.jpg$')
@dataclass(frozen=True)
class Link:
    url:str
    binding:str
    declared:int=0

def public_media(url, hosts=MEDIA_HOSTS):
    try:
        u=urlsplit(url)
        return (u.scheme=='https' and u.hostname in hosts and not u.username and not u.password
                 and u.port in (None,443) and not u.fragment)
    except ValueError:return False

def official_links(selected, product):
    if not public_media(selected):return []
    page=product.get('image_front_url',''); m=FRONT.search(selected); n=FRONT.search(page)
    if not m or not n or not public_media(page) or selected[:m.start()]!=page[:n.start()] or m.group(1,2)!=n.group(1,2):return []
    info=(product.get('images') or {}).get(m[1],{})
    if str(info.get('rev'))!=m[2]: return []
    sizes=info.get('sizes',{})
    result=[]
    dim=lambda sz:max(int(sz.get('w',0)),int(sz.get('h',0)))
    for v in ('full','400'):
        sz=sizes.get(v)
        if v!=m[3] and sz and dim(sz)>dim(sizes.get(m[3],{}))*1.20:
            result.append(Link(selected[:m.start()]+'/'+m[1]+'.'+m[2]+'.'+v+'.jpg','same-provider-photo-revision',dim(sz)))
    return sorted(result,key=lambda x:x.declared,reverse=True)

class HtmlChoices(HTMLParser):
    def __init__(self):
        super().__init__(convert_charrefs=True);self.groups=[];self.picture=None
    def handle_starttag(self,tag,attrs):
        a=dict(attrs)
        if tag=='picture': self.picture=[]; self.groups.append(self.picture)
        if tag in ('source','img'):
            if self.picture is not None:self.picture.append((tag,a))
            elif tag=='img':self.groups.append([(tag,a)])
    def handle_endtag(self,tag):
        if tag=='picture':self.picture=None

def same_element_links(html,page,selected,hosts=MEDIA_HOSTS):
    if not public_media(selected,hosts) or len(html)>512_000:return []
    p=HtmlChoices();p.feed(html); found={}
    for group in p.groups:
        u=[]
        for tag,a in group:
            for k in ('src','data-src','data-original','data-lazy-src'):
                if a.get(k) and (tag=='img' or k!='src'):u.append((urljoin(page,a[k]),0))
            for k in ('srcset','data-srcset'):
                for part in (a.get(k) or '').split(','):
                    v=part.strip().split()
                    if len(v)==2 and re.fullmatch(r'\d{1,5}w',v[1]):
                        u.append((urljoin(page,v[0]),int(v[1][:-1])))
                    elif len(v)==2 and re.fullmatch(r'[1-9]\d?(\.\d)?x',v[1]):u.append((urljoin(page,v[0]),int(100*float(v[1][:-1]))))
        if not any(x==selected for x,_ in u):continue
        for x,w in u:
            if x!=selected and public_media(x,hosts):
                found[x]=max(w,found.get(x,0))
    return [Link(x,'same-html-image-element',w) for x,w in sorted(found.items(),key=lambda p:-p[1])][:2]

def decode(blob):
    if not 0<len(blob)<=LIMIT:raise ValueError('byte-limit')
    with Image.open(io.BytesIO(blob)) as raw:
        if raw.format not in ('JPEG','PNG','WEBP') or getattr(raw,'is_animated',False):raise ValueError('format')
        if raw.width*raw.height>12_000_000:raise ValueError('pixel-limit')
        img=ImageOps.exif_transpose(raw)
        profile=img.info.get('icc_profile')
        if profile:
            img=ImageCms.profileToProfile(img,ImageCms.ImageCmsProfile(io.BytesIO(profile)),ImageCms.createProfile('sRGB'),outputMode='RGB')
        else:img=img.convert('RGB')
        return img

LANCZOS=Image.Resampling.LANCZOS
def asrgb(img):return np.asarray(img,dtype=np.float32)/255
def gray(t):return t@np.array((.299,.587,.114),np.float32)

def detail(selected,candidate):
    # Compare native fine detail with a reconstruction constrained to baseline resolution.
    scale=min(1,1100/max(candidate.size)); size=tuple(max(1,round(k*scale)) for k in candidate.size)
    if max(size)<max(selected.size)*1.22:return {'reason':'no-measurable-resolution-benefit'}
    ref=gray(asrgb(candidate.resize(size,LANCZOS)))
    if min(size)<8:return {'reason':'tiny-image'}
    from PIL import ImageFilter
    projected=candidate.resize(selected.size,LANCZOS).resize(size,LANCZOS)
    interp=gray(asrgb(projected))
    gx,gy=np.gradient(interp); support=np.abs(gx)+np.abs(gy)
    low=max(0.003,float(np.quantile(support,0.2))); high=max(0.035,float(np.quantile(support,0.85)))
    edge=support>=high; flat=support<=low
    residual=np.abs(ref-interp)
    signal=float(residual[edge].mean()) if edge.any() else 0
    noise=float(residual[flat].mean()) if flat.any() else 0
    x,y=np.gradient(ref); real=float((np.abs(x)+np.abs(y))[edge].mean()) if edge.any() else 0
    base=float(support[edge].mean()) if edge.any() else 0
    sharp=real/max(base,1e-6)
    # Also reject a candidate that is merely an interpolated copy of the received pixels.
    selected_interp=gray(asrgb(selected.resize(size,LANCZOS)))
    improvement_mad=float(np.abs(ref-selected_interp)[edge].mean()) if edge.any() else 0
    return dict(edge_signal=signal,flat_noise=noise,edge_ratio=sharp,upsample_edge_mad=improvement_mad,
        passed=signal>=.004 and signal>=1.45*max(noise,.001) and sharp>=1.025 and improvement_mad>=.006)

def compare(original,candidate,binding):
    if binding not in ('same-provider-photo-revision','same-html-image-element'):return {'reason':'unbound'}
    try:a=decode(original);b=decode(candidate)
    except Exception as e:return {'reason':'unreadable-image','kind':type(e).__name__}
    data={'selected_size':list(a.size),'candidate_size':list(b.size)}
    if abs((b.width/b.height)/(a.width/a.height)-1)>.024:return data|{'reason':'aspect-mismatch'}
    # Native pixels alone don't establish visual quality or identity.
    if b.width*b.height<a.width*a.height*1.44:return data|{'reason':'already-good-or-no-size-gain'}
    size=(192,192); aa=asrgb(a.resize(size,LANCZOS));bb=asrgb(b.resize(size,LANCZOS))
    diff=np.abs(aa-bb).mean(2)
    tiles=diff.reshape(12,16,12,16).mean(axis=(1,3))
    ag,bg=gray(aa),gray(bb); amin=ag-ag.mean();bmin=bg-bg.mean()
    corr=float((amin*bmin).mean()/(max(1e-6,ag.std()*bg.std())))
    colors=np.abs((aa-aa.mean(2,keepdims=True))-(bb-bb.mean(2,keepdims=True))).mean()
    data.update(global_delta=float(diff.mean()),tile_max=float(tiles.max()),luma_corr=corr,chroma_delta=float(colors))
    if corr<.965 or data['global_delta']>.049 or data['tile_max']>.133 or colors>.028:return data|{'reason':'match-not-proven'}
    q=detail(a,b);data['detail']=q
    if not q.get('passed'):return data|{'reason':'detail-not-proven'}
    return data|{'reason':'upgrade','transfer':'original-unmodified-bytes'}

def choose(selected, links, fetch):
    attempts=[]
    for link in links[:2]:
        try:blob,extra=fetch(link.url); verdict=compare(selected,blob,link.binding)
        except Exception as e:
            attempts.append({'url':link.url,'reason':'unavailable','kind':str(e)[:120]});continue
        attempts.append({'url':link.url,'binding':link.binding,**extra,**verdict})
        if verdict['reason']=='upgrade':return blob, {'selected':link.url,'decision':'upgrade','attempts':attempts}
    return selected,{'selected':None,'decision':'keep-selected','attempts':attempts}
