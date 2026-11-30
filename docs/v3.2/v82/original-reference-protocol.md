# Independent original Qwen reference — metadata stage only

Status: **PREPARED / ORIGINAL WEIGHTS NOT DOWNLOADED / INFERENCE NOT RUN**.

## Missing proof and new hypothesis

Saved `v70-resumed-parity/RESULT.md` and `protocol.json` compare the application wrapper and upstream common llama.cpp paths using the same Q4_K_M GGUF, shared libraries and model context. First-step logits and64 teacher-forced generation positions agree. `v68-core/upstream-parity-command.json` invokes llama-completion on that GGUF; it does not execute original Hugging Face weights. These completed tests must not be rerun. They rule out the tested wrapper differences but cannot rule out conversion, quantization or a shared llama.cpp implementation issue.

**New falsifiable hypothesis:** some observed semantic failures arise in the deployed GGUF/runtime path rather than being unavoidable behavior of the original pinned Qwen3.5-2B. Original-reference inference may distinguish those explanations. It cannot, alone, distinguish quantization from conversion, shared-engine behavior or mismatched upstream model revisions.

The original saved official identity is `Qwen/Qwen3.5-2B@15852e8c16360a2fea060d615a32b45270f8a8fc` (`v68-core/official-source.json`). No original baseline safetensors inventory/config/tokenizer was found in saved evidence. The GGUF derivative identifies the model family but does not prove the exact original revision used for conversion; establish compatibility before attributing a difference to quantization.

## Fixed independent implementation

Read-only GitHub discovery resolved Transformers main to commit `349814829b7758e7e3955490754d9e18bf2d72f2` (observed version5.25.0.dev0). At that immutable commit, source contains Qwen3_5ForCausalLM, Qwen3_5ForConditionalGeneration, Qwen3_5TextModel and pure Torch gated-delta/convolution fallbacks. Four observed Git blob identities are pinned in `.github/probes/original-reference-pins.json`. Architectural source support is **not** a successful CPU load or inference proof.

The saved official Qwen README lines674–686 requires latest Transformers from Git main plus torchvision and Pillow; it does not pin a minimum5.2 version. The inspected fixed setup declares torch>=2.6, safetensors>=0.8.0, optional accelerate>=1.1.0 and a kernels dependency. Exact installed versions must be retained if execution proceeds. Kernel decorators/defaults require offline CPU validation; no external kernel/code fetch is authorized implicitly. E5's Transformers4.57.6 is not assumed compatible.

## Executable metadata-only boundary

`.github/workflows/original-reference.yml` executes `.github/probes/original-reference-metadata.py`. The script fetches only:

- Repository JSON at the fixed original HF revision, including reported LFS sizes and SHA256 values.
- An exact small-file allowlist: config, tokenizer config/template, optional processor/generation config and safetensors **index JSON**. Actual bytes are checked against the pinned-revision Git/LFS identities.
- The independent Transformers **source-code archive**, bounded to128MiB, with its SHA256 recorded and four selected file Git blobs checked against the independently observed pins. The archive is cached for later use.

No safetensors weight file, large tokenizer body, projector, dependency installation, remote inference or model execution exists in this stage. Reported LFS hashes are metadata identities, not claims that unreceived full weight bytes were independently verified. The script records checkpoint size, actual runner physical RAM, a conservative F32-load estimate, architecture and dependency uncertainty; it never claims CPU/Android fit from source inspection.

## Later execution contract — not implemented by this stage

After reviewing fixed metadata, asset hashes and resource feasibility:

1. Recover exact source/runtime/weights from existing caches first; only genuinely missing pinned original assets may be fetched and verified. Preserve source/weight caches for interruption recovery. No replacement model or production registry changes.
2. Reuse the two frozen **nonthinking** V8.2 requests and saved GGUF outputs from `docs/v3.2/v82/dialogue-mode`, not new GGUF inference. Preserve system/messages and serialized prompt bytes. Render the pinned original tokenizer template and report exact prefix/prompt equivalence before generation; compare token IDs only where actual native IDs are available, never invent that comparison from token counts.
3. At most two original-reference generation calls, matched greedy settings,2048 generated-token cap and an explicit per-call wall bound. No grammar, changed instruction, stochastic retuning or larger thinking budget. Record original runtime/config/assets, CPU dtype, token IDs, raw/final response, stop reason and peak process RAM. Length/timeouts are failures, never complete semantic answers.
4. Original PASS versus GGUF FAIL establishes a deployment-path difference needing isolation. Both FAIL supports a model/task limitation. No result alone promotes the original weights, a new quantization, Android/Samsung acceptance, Scientific RAG or Gate02.

CPU reference loading may need substantially more than the model's stored BF16/F16 bytes: F32 conversion, vision components, loading copies and activations can exceed a small runner's useful budget. Neither exact size nor CPU speed is asserted before the metadata result. No multi-GB transfer or original model execution is performed by this preparation.
