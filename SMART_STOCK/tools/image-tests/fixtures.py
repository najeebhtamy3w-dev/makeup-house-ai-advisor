from pathlib import Path
from io import BytesIO
from zipfile import ZipFile,ZIP_DEFLATED
import openpyxl
from openpyxl.drawing.image import Image
from PIL import Image as PIL
import xml.etree.ElementTree as ET
root=Path(__file__).resolve().parent/'generated';root.mkdir(exist_ok=True)
for i in range(110):
    PIL.new('RGB',(64+i%8,64),((i*73)%256,(i*31)%256,(i*13)%256)).save(root/f'p{i}.png')
headers=['اسم المجموعة','اسم الصنف','الوحدة','حبة','الباركود','الكمية','التكلفة','إجمالي التكلفة','التاريخ','تصوير المنتج']
def book(count,images,path):
    b=openpyxl.Workbook();s=b.active;s.title='تصدير بلاس';s.append(headers)
    for i in range(count):
        s.append(['تجريبي',f'صنف {i}','حبة','1',f'{i:012d}' if i%9 else '',0,'12.50',0,'2027-12-31',''])
        s.row_dimensions[i+2].height=65
        if i<images:
            im=Image(root/f'p{i%110}.png');im.width=im.height=60;s.add_image(im,f'J{i+2}')
    b.save(path)
book(100,60,root/'partial.xlsx');book(100,0,root/'empty.xlsx');book(100,100,root/'full.xlsx')
b=openpyxl.load_workbook(root/'empty.xlsx');s=b.active;s.delete_cols(10);b.save(root/'plus.xlsx')
def mutate(name,fn):
    with ZipFile(root/'partial.xlsx') as z: parts={n:z.read(n) for n in z.namelist()}
    fn(parts)
    with ZipFile(root/name,'w',ZIP_DEFLATED) as z:
        for n,v in parts.items():z.writestr(n,v)
ns={'x':'http://schemas.openxmlformats.org/drawingml/2006/spreadsheetDrawing'}
def anchors(parts,mode):
    key='xl/drawings/drawing1.xml';d=ET.fromstring(parts[key]);a=d[0]
    if mode=='two':
        a.tag='{'+ns['x']+'}twoCellAnchor';a.remove(a.find('x:ext',ns));to=ET.Element('{'+ns['x']+'}to')
        for n,v in [('col','10'),('colOff','0'),('row','2'),('rowOff','0')]:ET.SubElement(to,'{'+ns['x']+'}'+n).text=v
        a.insert(1,to)
    elif mode=='span':a.find('x:from/x:col',ns).text='8'
    elif mode=='duplicate':d.append(ET.fromstring(ET.tostring(a)))
    parts[key]=ET.tostring(d)
mutate('two.xlsx',lambda p:anchors(p,'two'))
mutate('outside.xlsx',lambda p:anchors(p,'span'))
mutate('duplicate.xlsx',lambda p:anchors(p,'duplicate'))
mutate('corrupt.xlsx',lambda p:p.__setitem__('xl/media/image1.png',b'broken'))
mutate('missing.xlsx',lambda p:p.pop('xl/media/image1.png'))
mutate('rich.xlsx',lambda p:p.__setitem__('xl/richData/rdrichvalue.xml',b'<unsupported/>'))
def external(p):
    key='xl/drawings/_rels/drawing1.xml.rels';d=ET.fromstring(p[key]);d[0].set('Target','https://example.invalid/no-network.png');d[0].set('TargetMode','External');p[key]=ET.tostring(d)
mutate('external.xlsx',external)
print(root)
if __name__=='__main__':
    import sys
    if '--performance' in sys.argv:
        for count,images in [(100,100),(1000,1000),(4328,1000),(10000,100),(50000,100)]:
            book(count,images,root/f'perf_{count}.xlsx')
