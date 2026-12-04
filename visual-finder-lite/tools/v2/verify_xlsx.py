"""Independent cell/style/image oracle around the production Java package editor."""
from pathlib import Path
import subprocess, hashlib, json, time, zipfile, shutil, resource
from openpyxl import Workbook, load_workbook
from openpyxl.drawing.image import Image
from PIL import Image as PIL

here=Path(__file__).resolve().parent
out=here/'results';out.mkdir(exist_ok=True)
classes=out/'classes';classes.mkdir(exist_ok=True)
source=here.parents[1]/'app/src/main/java/com/makeuphouse/visualfinderlite/excel/XlsxPackage.java'
compiler=['javac'] if shutil.which('javac') else ['java','com.sun.tools.javac.Main']
subprocess.run(compiler+['-d',str(classes),str(source),str(here/'PackageHarness.java')],check=True)
for name,color in [('old','red'),('new','blue'),('second','green')]:
    PIL.new('RGB',(480,640),color).save(out/f'{name}.png')
reports=[]
def sha(p):return hashlib.sha256(Path(p).read_bytes()).hexdigest()
def fixture(name,rows=12,photos=True,column=True):
    w=Workbook();s=w.active;s.title='تصدير بلاس'
    headers=['اسم المجموعة','اسم الصنف','الوحدة','العبوة / الحبة','الباركود','الكمية','التكلفة','إجمالي التكلفة','تاريخ الانتهاء']
    if column:headers+=['تصوير المنتج']
    headers+=['بيانات إضافية'];s.append(headers)
    for i in range(rows):
        s.append(['مجموعة أ' if i%2 else 'مجموعة ب',f'منتج {i}','حبة',1,'0000123456789' if i<2 else str(i).zfill(13),i,12.75,f'=F{i+2}*G{i+2}','2027-01-02']+([''] if column else [])+['لا يتغير'])
    s['B2'].font=s['B2'].font.copy(bold=True);s['E2'].number_format='@';s.row_dimensions[2].height=100;s.column_dimensions['J'].width=25
    if photos:
        for cell in ['J2','J4']+[f'J{r}' for r in range(10,rows+1,20) if rows>=6000]:s.add_image(Image(out/'old.png'),cell)
    other=w.create_sheet('أخرى');other.append(['بيانات','00123','=1+2']);other.merge_cells('A2:B2');other['A2']='محفوظة'
    p=out/f'{name}.xlsx';w.save(p);return p

def cells(w):
    return {s.title:{c.coordinate:(c.value,c.data_type,c.number_format,str(c._style)) for row in s for c in row if c.value is not None} for s in w}
def run(p,name,photo=9,added=False,replacements=((2,'new'),(3,'second'))):
    dest=out/f'{name}.xlsx';before=sha(p)
    args=['java','-Xmx512m','-cp',str(classes),'PackageHarness',str(p),str(dest),str(photo),str(added).lower()]
    for row,image in replacements:args += [str(row),str(out/f'{image}.png')]
    rss=out/f'{name}_rss_kb.txt'
    timed_args=['/usr/bin/time','-f','%M','-o',str(rss)]+args if Path('/usr/bin/time').exists() else args
    t=time.monotonic();r=subprocess.run(timed_args,check=True,capture_output=True,text=True);elapsed=time.monotonic()-t
    a,b=load_workbook(p),load_workbook(dest)
    assert a.sheetnames==b.sheetnames
    assert all(sa.max_row==sb.max_row for sa,sb in zip(a,b)), 'Row dimensions changed'
    assert all(sa.max_column==sb.max_column or (added and sa==a.worksheets[0] and sb.max_column==max(sa.max_column,photo+1)) for sa,sb in zip(a,b)), 'Column dimensions changed'
    expected=cells(a);actual=cells(b)
    if added: actual[b.worksheets[0].title].pop(f'{chr(65+photo)}1')
    assert expected==actual, 'Cell values/types/formulas/styles changed'
    assert before==sha(p),'Source hash changed'
    # All unedited ZIP parts are literally unchanged, including workbook metadata/other sheets.
    with zipfile.ZipFile(p) as za,zipfile.ZipFile(dest) as zb:
        allowed={'[Content_Types].xml'}
        allowed|={n for n in za.namelist() if n.startswith('xl/drawings/') and (n.endswith('.xml') or n.endswith('.rels'))}
        if added or not a.worksheets[0]._images:allowed|={'xl/worksheets/sheet1.xml','xl/worksheets/_rels/sheet1.xml.rels'}
        for n in za.namelist():
            if n not in allowed:assert za.read(n)==zb.read(n),f'Unrelated part changed: {n}'
    pictures=b.worksheets[0]._images
    locations=[(im.anchor._from.row+1,im.anchor._from.col) for im in pictures]
    for row,image in replacements:assert locations.count((row,photo))==1,'Missing or overlapping replacement'
    changed={r for r,_ in replacements}
    for original in a.worksheets[0]._images:
        row=original.anchor._from.row+1;col=original.anchor._from.col
        current=next(im for im in pictures if im.anchor._from.row+1==row and im.anchor._from.col==col)
        assert type(original.anchor)==type(current.anchor),'Existing anchor type changed'
        assert original.anchor._from==current.anchor._from,'Image origin/offset changed'
        if hasattr(original.anchor,'ext'):assert original.anchor.ext==current.anchor.ext,'Image extent changed'
        if hasattr(original.anchor,'to'):assert original.anchor.to==current.anchor.to,'Image end anchor changed'
        if row not in changed:assert original._data()==current._data(),'Untouched image changed'
    reports.append({'case':name,'PASS':True,'seconds':elapsed,'host_peak_rss_kb':int(rss.read_text().strip()) if Path('/usr/bin/time').exists() else None,'source_bytes':p.stat().st_size,'output_bytes':dest.stat().st_size,'source_sha256':before,'output_sha256':sha(dest),'production':r.stdout.strip(),'image_count':len(pictures)})

p=fixture('mixed');run(p,'mixed_result')
run(fixture('missing',photos=False),'missing_result')
run(fixture('no_column',photos=False,column=False),'added_column_result',photo=10,added=True)
run(fixture('large6000',rows=6000),'large6000_result')
blank=fixture('formatted_empty',photos=False,column=False)
w=load_workbook(blank);w.active['B100'].number_format='@';w.save(blank)
run(blank,'formatted_empty_result',photo=10,added=True)
run(p,'no_changes',replacements=())
# Shared media targets: two anchors reference one package image; changing one must not alter the other.
shared=out/'shared.xlsx'
with zipfile.ZipFile(p) as z,zipfile.ZipFile(shared,'w',zipfile.ZIP_DEFLATED) as outzip:
    for n in z.namelist():
        data=z.read(n)
        if n=='xl/drawings/_rels/drawing1.xml.rels':data=data.replace(b'/xl/media/image2.png',b'/xl/media/image1.png')
        outzip.writestr(n,data)
run(shared,'shared_result')
# Security boundaries use actual malicious ZIP/XML packages.
for name,entry,data in [('traversal','../escape',b'bad'),('entity','xl/workbook.xml',b'<!DOCTYPE x [<!ENTITY ext SYSTEM "file:///etc/passwd">]><x>&ext;</x>'),('incell','xl/cellimages.xml',b'<x/>')]:
    bad=out/f'{name}.xlsx'
    with zipfile.ZipFile(p) as z,zipfile.ZipFile(bad,'w') as dest:
        for n in z.namelist():
            if n!=entry:dest.writestr(n,z.read(n))
        dest.writestr(entry,data)
    r=subprocess.run(['java','-cp',str(classes),'PackageHarness',str(bad),'reject'],capture_output=True,text=True)
    assert r.returncode==0 and 'Rejected:' in r.stdout,(name,r.stderr)
    reports.append({'case':name,'PASS':True,'result':r.stdout.strip()})
bomb=out/'zip_bomb.xlsx'
with zipfile.ZipFile(p) as original,zipfile.ZipFile(bomb,'w',zipfile.ZIP_DEFLATED) as dest:
    for n in original.namelist():dest.writestr(n,original.read(n))
    dest.writestr('xl/padding.xml',b'0'*(2*1024*1024))
r=subprocess.run(['java','-cp',str(classes),'PackageHarness',str(bomb),'reject'],capture_output=True,text=True)
assert r.returncode==0 and 'Rejected: ZIP expansion ratio' in r.stdout
reports.append({'case':'zip_bomb','PASS':True,'result':r.stdout.strip()})
(out/'integrity_report.json').write_text(json.dumps(reports,ensure_ascii=False,indent=2))
print(json.dumps(reports,ensure_ascii=False,indent=2))
