import json
from pathlib import Path
from PIL import Image,ImageDraw,ImageFont
import numpy as np
from acquisition import decode,asrgb,gray
root=Path(__file__).absolute().parent.parent
out=root/'out'
rows=json.loads((out/'observed-results.json').read_text())
font='/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf'; big=ImageFont.truetype(font,24); small=ImageFont.truetype(font,16); bold=ImageFont.truetype(font,18)
def box(im,w,h):
 im=im.copy();im.thumbnail((w,h)); bg=Image.new('RGB',(w,h),'#fffefa');bg.paste(im,((w-im.width)//2,(h-im.height)//2));return bg
def focus(a,b):
 # Choose a text/detail-rich patch using only the selected image before seeing the higher-res candidate.
 target=(240,max(48,round(240*a.height/a.width))) if a.width>=a.height else (max(48,round(240*a.width/a.height)),240)
 z=gray(asrgb(a.resize(target,Image.Resampling.LANCZOS)));gy,gx=np.gradient(z);e=abs(gx)+abs(gy)
 h,w=z.shape; cw=max(24,round(w*.51));ch=max(20,round(h*.35))
 pts=[(float(e[j:j+ch,i:i+cw].mean()),i,j) for j in range(0,h-ch+1,max(1,ch//4)) for i in range(0,w-cw+1,max(1,cw//4))]
 _,i,j=max(pts)
 def crop(im):
  xx=im.width/w;yy=im.height/h
  q=im.crop((round(i*xx),round(j*yy),round((i+cw)*xx),round((j+ch)*yy)))
  q.thumbnail((308,145),Image.Resampling.LANCZOS)
  if q.width<250 and q.height<113:
   scale=min(270/q.width,128/q.height)
   if scale>1:q=q.resize((round(q.width*scale),round(q.height*scale)),Image.Resampling.LANCZOS)
  return q
 return crop(a),crop(b)
def sheet(group, entries,name):
 w=1270;top=88;rh=180
 p=Image.new('RGB',(w,top+rh*len(entries)+31),'#f1e9dd');d=ImageDraw.Draw(p)
 d.text((14,10),'VISUAL FINDER LITE V3.6  /  '+group,fill='#4a1a24',font=big)
 labels=['SELECTED PUBLIC ASSET','ACQUIRED / UNCHANGED','SAME DETAIL — SELECTED','SAME DETAIL — ACQUIRED']
 for i,t in enumerate(labels):d.text((14+315*i,47),t,fill='#4a1a24',font=small)
 for i,r in enumerate(entries):
  yy=top+i*rh;pdir=root/'media'/r['code']
  title=f"{r['code']} / {r['name'][:70]}  |  {r['decision'].upper()} "
  if r['selected_accessible']:title+=f"| {r['baseline_size'][0]}x{r['baseline_size'][1]} → {r['chosen_size'][0]}x{r['chosen_size'][1]}"
  d.text((14,yy),title,fill='#231c15',font=bold)
  if not r['selected_accessible']:continue
  a=decode((pdir/'baseline.jpg').read_bytes());b=decode((pdir/'chosen.jpg').read_bytes())
  before,after=focus(a,b)
  for j,im in enumerate([a,b,before,after]):
   p.paste(box(im,303,145),(12+j*315,yy+25))
 d.text((15,top+rh*len(entries)+5),'Image credits: Open Beauty Facts contributors, CC BY-SA. Exact links in the evidence manifest.',fill='#4a1a24',font=small)
 p.save(out/name,quality=92)
groups=sorted({r['group'] for r in rows})
for group in groups:sheet(group,[r for r in rows if r['group']==group],f'{group}-comparisons.jpg')
winners=[r for r in rows if r['decision']=='upgrade']
preview=[]
for group in groups:
 selected=[r for r in winners if r['group']==group]
 if selected:preview.append(max(selected,key=lambda r:max(r['chosen_size'])/max(r['baseline_size'])))
if (k:=next((r for r in rows if r.get('baseline_kind')=='full' and r['selected_accessible']),None)):preview.append(k)
sheet('SELECTED EXAMPLES',preview,'VFL-ACQUISITION-BEFORE-AFTER.jpg')
