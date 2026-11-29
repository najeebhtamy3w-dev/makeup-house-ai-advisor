# One isolated Gemma3 candidate — prepared, not executed

Hypothesis: the current 2B baseline's actual Arabic/context failures, despite verified template parity, justify one bounded multilingual 4B text candidate rather than another prompt rewrite. Earlier Qwen/Phi results remain unchanged. No prior Gemma3 project execution evidence was recovered; this is a new development probe, not a claim that none exists elsewhere.

Google's original Gemma3 card describes instruction-tuned text/image models and over140 training languages. That does not establish Yemeni Arabic quality, scientific reliability, this quantization's quality or mobile performance. The Unsloth derivative declares google/gemma-3-4b-it and the Gemma licence. Live HF LFSmetadata verified exact revision/file/size/SHA in gemma3-manifest.json; no weights downloaded in this workspace.

Official primary references:
- https://huggingface.co/google/gemma-3-4b-it
- https://gemma.ai/models/gemma-3/
- https://gemma.ai/resources/terms/ (current terms snapshot retained)
- https://gemma.ai/resources/prohibited-use/ (snapshot retained)
- https://huggingface.co/unsloth/gemma-3-4b-it-GGUF
- https://raw.githubusercontent.com/ggml-org/llama.cpp/b1b770d90d94cad9e9ea5b993bdbc383a522fb28/tools/server/README.md

Terms are Gemma, not Apache. Evaluation uses synthetic nonclinical cosmetic questions, no private/customer data, prescription/diagnosis, paid API or public model service. This is not a legal opinion about future deployment. Any later deployment requires implementing applicable notices/restrictions; no app registry or APK model change occurs here. The exact verified public-model cache is separate from Debug signing caches and carries the agreement, policy, notice and manifest. No weights/server binaries are artifacts or Git blobs.

Runtime feasibility is provisional: pinned llama has Gemma-format support and CPU execution; model file is2489894016bytes, with additional KV/runtime memory. This workflow measures x86_64 Host VmHWM. ARM64/JNI loading, 8GB/12GB Samsung RAM/thermal/speed and vision-projector compatibility remain untested. No promotion from model-card benchmarks or file size.

Only four real generation calls: two matched latest2B context cases, then two new subject-separation/INCI cases. Embedded GGUF Jinja is confirmed and actual rendered prompts saved before inference. Native server applies its own tokenizer/EOG and SSE logs preserve raw text, usage, timings, measured TTFT and finish reason. Greedy temperature0/seed42/max256tokens; no repair, prompt iteration or candidate tournament. Prior2B raw-role content is retained, but model/template/API/platform differences prevent an exact causal quality or speed comparison. These are development cases, not final holdout acceptance.

Root publishes this independent workflow/probe path only after review; it does not trigger the engineering APK path filters. Build pinned CPU server first, then download/reuse one SHA-verified candidate. Save verified candidate cache even if inference later fails, without including it in evidence artifacts. Job25min, script22min total deadline; four bounded calls only. Raw completion is not semantic/scientific PASS. A later manual semantic assessment must include failures, invented actions/sources, correction and negation fidelity, subject separation and truncation; no keyword-only score or aggregate80/100 certification from four cases.
