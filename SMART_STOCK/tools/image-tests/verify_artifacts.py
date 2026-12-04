"""Independent openpyxl verification of the Java image-boundary test outputs."""
from pathlib import Path
import openpyxl,hashlib,json,shutil
root=Path(__file__).resolve().parent/'generated'
out=Path(__file__).resolve().parents[2]/'delivery'/'v1.4.0-dev';out.mkdir(parents=True,exist_ok=True)
def pictures(path):
    sheet=openpyxl.load_workbook(path).active
    result={}
    for im in sheet._images:
        row,col=im.anchor._from.row+1,im.anchor._from.col
        assert col==9 and row not in result
        result[row]=hashlib.sha256(im._data()).hexdigest()
    return result
initial=pictures(root/'partial.xlsx');final=pictures(root/'output.xlsx');again=pictures(root/'again.xlsx')
assert len(initial)==60 and len(final)==80 and final==again
assert all(final[row]==sha for row,sha in initial.items() if row not in range(2,7))
assert all(final[row]!=initial[row] for row in range(2,7))
assert not openpyxl.load_workbook(root/'plus.xlsx').active._images
for src,dst in [('partial.xlsx','SMART_STOCK_SAMPLE_PARTIALLY_PHOTOGRAPHED.xlsx'),('output.xlsx','SMART_STOCK_SAMPLE_INCREMENTAL_PHOTOGRAPHY_OUTPUT.xlsx'),('plus.xlsx','SMART_STOCK_SAMPLE_WITHOUT_IMAGES.xlsx')]:shutil.copyfile(root/src,out/dst)
report={'scope':'Java OOXML image boundary + independent openpyxl verification; not full Android acceptance','products':100,'initially_photographed':60,'newly_photographed_products':20,'replaced_images':5,'final_photographed_products':80,'without_images':20,'completion_percent':80,'image_row_mapping':'PASS','image_preservation':'PASS','duplicate_image_prevention':'PASS','second_export_sha_by_row':{str(k):v for k,v in again.items()},'quantity_consistency':'NOT_TESTED_THROUGH_ANDROID','dual_export_verification':'NOT_TESTED_THROUGH_ANDROID','real_camera':'NOT_TESTED','android_build':'BLOCKED','sample_quantities':'Uncounted synthetic template values; not an executed Android count session','host_assertions':184}
(out/'SMART_STOCK_IMAGE_ROUNDTRIP_VERIFICATION.json').write_text(json.dumps(report,ensure_ascii=False,indent=2))
if (root/'performance_streamed.jsonl').exists():shutil.copyfile(root/'performance_streamed.jsonl',out/'SMART_STOCK_HOST_IMAGE_PERFORMANCE.jsonl')
print('PASS independent openpyxl: 60 -> 80 -> 80, row/column checks, 55 unchanged image hashes, 5 replacements, Plus no images')
