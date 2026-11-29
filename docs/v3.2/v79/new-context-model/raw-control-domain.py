"""NEW matched Layer-A control for the two new context seam cases; no JSON grammar/tools."""
import json,pathlib,subprocess,time
out=pathlib.Path(__file__).resolve().parent/'raw-control-domain';out.mkdir(exist_ok=True)
binary='/workspace/scratch/94abed0b16f7/context-probe-bin/mh-ai-session'
model='/workspace/scratch/921845f84f0b/toolchain/native-recovery/qwen35-2b.gguf'
cases=[{'id':'new-preference-ack','question':'أنا أفضل العبوة الصغيرة والقوام الجِل؛ هذه تفضيلات فقط، لا تختار لي منتجًا الآن.'},{'id':'new-yemeni-correction-ack','previous':'كنت أفضّل العبوة الصغيرة والقوام الجل.','question':'عدّلت طلبي: العبوة الكبيرة بدل الصغيرة، وخلي القوام جل زي ما قلت لك. ما أبغاش ترشيح الآن.'}]
system='You are a local scientific cosmetic assistant for employees. No prices/budget/sales/medical diagnosis/drug prescriptions. أجب بالعربية الطبيعية على طلب المستخدم الحالي. افهم السياق والتصحيحات والنفي، واحتفظ بالتفضيلات التي لم يغيّرها. لا تخترع معلومات عن المنتجات أو توفرها ولا تدّع بحثًا أو إجراءً لم يحدث. لا تعرض تفكيرًا خفيًا.'
requests=[]
for c in cases:
 prompt='<|im_start|>system\n'+system+'<|im_end|>\n'
 if c.get('previous'):prompt+='<|im_start|>user\n'+c['previous']+'<|im_end|>\n<|im_start|>assistant\nهل تريد وصف تفضيلاتك فقط؟<|im_end|>\n'
 prompt+='<|im_start|>user\n'+c['question']+'\n/no_think<|im_end|>\n<|im_start|>assistant\n<think>\n\n</think>\n\n'
 requests.append({'id':c['id'],'prompt':prompt,'task':'diagnostic','max_tokens':256,'allowed_claim_ids':[],'allowed_product_ids':[]})
(out/'requests.jsonl').write_text(''.join(json.dumps(r,ensure_ascii=False)+'\n' for r in requests))
(out/'protocol.json').write_text(json.dumps({'scope':'Controlled domain-only raw comparison: identical raw control except added application cosmetic-domain system sentence; synthetic previous assistant question; no JSON grammar/tools/orchestration; not Android acceptance','calls':2,'cap':256,'sampling':'same native diagnostic greedy baseline','cases':cases,'source_commit':'952972cc9a6979b650870f174820f49645c290bc'},ensure_ascii=False,indent=2)+'\n')
start=time.monotonic()
with (out/'responses.jsonl').open('w') as stdout,(out/'native-stderr.log').open('w') as stderr:
 p=subprocess.Popen([binary,model],stdin=subprocess.PIPE,stdout=stdout,stderr=stderr,text=True)
 try:p.communicate((out/'requests.jsonl').read_text(),timeout=180)
 except subprocess.TimeoutExpired:p.kill();p.wait();raise
(out/'process.json').write_text(json.dumps({'exit':p.returncode,'elapsed_ms':round((time.monotonic()-start)*1000)})+'\n')
raise SystemExit(p.returncode)
