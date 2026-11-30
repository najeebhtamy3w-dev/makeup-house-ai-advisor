# Original-reference execution skeleton — not invoked

The metadata-only result is now available from run46429646618/artifact15384117162. Its exact report SHA256 is `7f47702a823dc23a9de037c85b4bc90e106501fbc600393ed68ac68e7248ad2e`. Original revision15852e8 has one4,548,221,488-byte BF16 safetensors file, reported SHA256 `aa33250c4fc64891ddfaba3a314fd9542ea371843c387178b425fbcc5ed680b1`. These are metadata identities; this preparation did not receive the weight bytes.

Full F32 loading is intentionally refused. Its conservative estimate is too close to the observed16.76GB runner physical RAM. The prepared policy uses original BF16 with the model's documented required F32 submodules, twoCPU threads and a conservative weight-resident/loading-copy-plus-runtime estimate of11.24GB. That is only a guard, not proof of fit or CPU compatibility.

Prepared paths:

- `.github/probes/original-reference-inference.py`
- `.github/probes/original-reference-inference.test.py`
- `.github/workflows/original-reference-inference.yml`

## Ordered execution boundary

1. Recover the exact reviewed metadata artifact and compare its report digest and original/runtime revisions.
2. Refuse unsafe available/physical RAM before transfers. F32 fallback is forbidden.
3. Recover the already verified Transformers source archive and compare its SHA256 `7bee96c066e69260f3d6934acdeeca8e490bff7dcb702221692b2e45748941b4` before installation. Direct CPU dependencies are pinned: torch2.11.0, torchvision0.26.0, safetensors0.8.0 and Pillow11.3.0. Installed transitive versions must be retained in `dependencies.txt`.
4. Execute a tiny **random** original-code conditional model, entirely offline/BF16/CPU, containing one linear-attention and one full-attention layer. Check finite prefill, cached decode and three generated steps. This is an operator/import compatibility check, never original model inference or intelligence evidence. Failures stop before weight transfer.
5. Recover the tokenizer and small model metadata. Cached files and metadata-artifact copies are checked before any missing file is fetched. No checkpoint is downloaded in this phase.
6. Render both existing frozen nonthinking conversations using the original tokenizer/template. Require exact serialized bytes to match both saved GGUF requests before allowing checkpoint transfer. Record actual original token IDs; do not invent native-ID equality from counts.
7. Recover the original checkpoint cache, then download only missing exact approved bytes. Preserve interrupted prefixes and refuse wrong hashes rather than replacing them. All downloads use bounded stream reads, size/range checks and deadlines.
8. Load the original checkpoint once and execute exactly two original-reference completions, using the existing frozen prompts, greedy decoding and2048-token caps. Reuse the recorded GGUF baseline responses; no new GGUF generation exists in this workflow. Per-token output IDs are flushed to evidence during generation so a timeout does not erase partial output.

## Runtime and resource controls

Pinned Transformers modeling source explicitly accepts `use_kernels=False`; its hub-kernel integration explicitly respects `USE_HUB_KERNELS=0`. Both are set. HF offline/telemetry flags are set, and Python socket connection APIs are denied before model/tokenizer generation. No remote model code is trusted. Eager CPU attention and pure Torch gated-delta/convolution fallbacks are required; the tiny check must demonstrate compatibility first.

Child processes have an OS-enforced **13GiB address-space ceiling**, which also bounds resident memory, plus a50ms RSS watcher and two-thread limits. The address-space cap may reject virtual reservations even when a less restrictive resident-only policy would fit; such a failure is recorded as a blocker, not a claim that the model cannot fit in RAM. Model loading has a240-second bound; each original completion has a600-second bound; a total supervisor deadline and process-group kill retain exit reason, elapsed time and observed peak RSS. No OOM/timeout/length stop becomes a complete answer.

The native GGUF and original reference may originate from different upstream revisions: that equivalence is still unknown. Original PASS/GGUF FAIL would identify a deployed-path difference, not prove quantization alone is responsible. Both FAIL would support a model/task limitation. Semantic review, application integration and Samsung acceptance remain separate.

## No automatic execution by code publication

The inference workflow triggers only a deliberate workflow dispatch or an exact public `.github/original-reference-execution-request.json`; **no request file was created**. Code publication alone does not invoke inference. Existing metadata workflow's broad `original-reference-*` path filter also matches these new files, so publish this skeleton with `[skip ci]` or narrow that old filter to avoid repeating completed metadata work.

If later execution is authorized internally after code/resource review, the public request must equal the script's exact fixed purpose/revision/report digest/frozen-request digest/BF16/13GiB/2048 settings and explicitly permit only missing original weights. Never include credentials or signing material.

Local validation only: eight offline contract tests, `validate-only`, Python compilation and diff checks pass. No runtime dependency installation, tiny model execution, tokenizer transfer, original weight download or original model generation was performed during preparation. Actual pinned-API compatibility remains to be proved by the tiny check.
