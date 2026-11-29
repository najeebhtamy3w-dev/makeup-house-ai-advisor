"""Read-only check against cached GGUF metadata; no generation/download/source mutation."""
import hashlib,json,pathlib,sys
sys.path.insert(0,'/workspace/scratch/921845f84f0b/toolchain/native-recovery/llama/gguf-py')
from gguf import GGUFReader
repo=pathlib.Path(__file__).resolve().parents[3]
model=pathlib.Path('/workspace/scratch/921845f84f0b/toolchain/native-recovery/qwen35-2b.gguf')
r=GGUFReader(model)
meta={k:r.fields[k].contents() for k in ['general.architecture','tokenizer.ggml.model','tokenizer.ggml.pre','tokenizer.ggml.eos_token_id','tokenizer.ggml.padding_token_id']}
template=r.fields['tokenizer.chat_template'].contents()
hash_template=hashlib.sha256(template.encode()).hexdigest()
saved=repo/'docs/v3.2/native-grounded-dialogue-v64-evidence/embedded-qwen35-2b-template.jinja'
assert hash_template==hashlib.sha256(saved.read_bytes()).hexdigest()
request=json.loads(next((repo/'docs/v3.2/v79/new-context-model/native-requests.jsonl').open()))
prompt=request['prompt']
prefix='<|im_start|>assistant\n<think>\n\n</think>\n\n'
assert prompt.endswith(prefix)
expected_branch="{{- '<think>\\n\\n</think>\\n\\n' }}"
assert expected_branch in template
assert '/no_think' not in template
result={'status':'READ_ONLY_PARITY_CHECK','model_bytes':model.stat().st_size,'metadata':meta,'template_sha256':hash_template,'matches_preserved_v64_template':True,'current_request_closed_think_prefix_matches_embedded_default':True,'template_enable_thinking_control':'explicit true opens think; false/undefined emits closed prefix','no_think_marker':'application adds literal user data; not a Qwen3.5 Jinja control; no evidence it is the root cause','tokenizer_add_bos_metadata':r.fields['tokenizer.ggml.add_bos_token'].contents() if 'tokenizer.ggml.add_bos_token' in r.fields else None,'tokenizer_add_eos_metadata':r.fields['tokenizer.ggml.add_eos_token'].contents() if 'tokenizer.ggml.add_eos_token' in r.fields else None,'native_tokenizer':'llama_tokenize(add_special=true,parse_special=true) both sizing and actual calls','native_stop':'llama_vocab_is_eog(vocab,tok), pinned backend recognizes im_end','retained_load_log':'docs/v3.2/v79/new-context-model/native-stderr.log lines143-158: EOS/EOT248046im_end; EOG includesim_end','no_template_or_native_fix_justified':True,'new_model_calls':0,'downloads':0,'production_changes':0,'scope':'Current text system/user path; not Native XML tools, Android/JNI or intelligence acceptance','prior_findings_reused':['docs/v3.2/native-grounded-dialogue-v64-evidence/template-inspection.json','docs/v3.2/native-grounded-dialogue-v64-evidence/GROUNDED_DIALOGUE_REPORT_AR.md']}
(repo/'docs/v3.2/v710/template-parity.json').write_text(json.dumps(result,ensure_ascii=False,indent=2)+'\n')
print(json.dumps(result,ensure_ascii=False,indent=2))
