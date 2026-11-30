# E5 position-row hypothesis — bounded recovery, not new acceptance

Status: **HYPOTHESIS / NOT TESTED**. No model inference, model download, tensor Range request, production code change, or new semantic PASS was performed for this investigation. Existing benchmark files remain unchanged.

## Recovered state

`native/embedding.cpp` is an isolated Host experiment. `native/CMakeLists.txt` does not link it into the runtime/JNI; `server/src/intelligence/knowledge-links.ts` explicitly reports `semantic_embeddings:false` and uses aliases, structured links, BM25 and rank fusion.

Saved results under `docs/v3.2/v68-semantic/`: Q8 cross-language top1 **0/4**, F16 cross-language **1/4**, and F16 same-language **4/4**. Four exploratory cases do not establish multilingual or scientific acceptance. The saved successful vectors have 384 dimensions and unit-norm errors below 3.6e-9. Source and model-card instructions use query/passage prefixes, mean pooling and L2 normalization; no specific defect in those three operations was established.

## One falsifiable hypothesis

The original saved config says `BertModel`, absolute positions, `pad_token_id:0` and `max_position_embeddings:512`, despite using an XLM-RoBERTa tokenizer. Its saved safetensors header contains an F32 position matrix of shape `[512,384]`.

The public F16 conversion instead records `bert.context_length:511`. The pinned llama.cpp XLM-RoBERTa conversion route removes `1 + pad_token_id` leading position rows, whereas the BertModel route does not apply that offset. The native experiment assigns positions starting at zero. **If** the F16 tensor's first row actually equals the original second row, reclassifying the BERT encoder as XLM-RoBERTa during conversion would shift every position lookup.

The 511/512 difference alone does not prove incorrect values, the exact converter revision used by the third-party conversion is not recorded, and this hypothesis does not explain the Q8 failure by itself. Do not “repair” only the context-length metadata: absent position rows cannot be restored by relabeling a dimension.

Relevant primary implementation at the project's pinned llama.cpp revision:

- https://github.com/ggml-org/llama.cpp/blob/b1b770d90d94cad9e9ea5b993bdbc383a522fb28/conversion/bert.py
- https://github.com/ggml-org/llama.cpp/blob/b1b770d90d94cad9e9ea5b993bdbc383a522fb28/src/models/bert.cpp

## Immutable public sources recovered from saved metadata

The F16 file was publicly published, not local-only. URLs below are reconstructed from recorded repository IDs, exact commit revisions and filenames; their present accessibility was not probed.

| Asset | Immutable URL | Recorded bytes | Recorded full-file SHA-256 |
|---|---|---:|---|
| Original | https://huggingface.co/intfloat/multilingual-e5-small/resolve/614241f622f53c4eeff9890bdc4f31cfecc418b3/model.safetensors | 470641600 | `1a55775f53449dac10a2bcbc312469fac40b96d53198c407081a831f81c98477` |
| F16 GGUF | https://huggingface.co/hdrrayan/multilingual-e5-small-gguf/resolve/7cdbf977cc0d1b5091a9dc41cd62405e6d0ca9f8/multilingual-e5-small-f16.gguf | 242360000 | `6a5b2dfb958f98c851028f8c08424458249359ea921314be378f8b82088dcac1` |

Source records: `intfloat__multilingual-e5-small.json` and `second-candidate-metadata.json`. The prior local model/binary paths under `../toolchain/native-recovery/` are absent. No replacement files were downloaded.

Both saved model cards record the MIT license: `ORIGINAL_MODEL_CARD.md` and `SECOND_CONVERSION_MODEL_CARD.md`. This is recorded provenance, not a new license assessment. The workflow retains only its bounded raw fragments as a GitHub Actions artifact; it does not add model fragments to Git, the installer, or the model registry.

## Proposed bounded comparison — requires coordinator approval

The saved original position tensor has data-relative byte offsets `[7168,793600]`; each F32 row is 1536 bytes. Its absolute row0 offset is `8 + H + 7168`, where H is the binary safetensors header length. The pretty-printed saved JSON does **not** preserve H.

The saved GGUF metadata omits the tensor directory and byte offsets. A metadata-only candidate layout calculation, preserving 124 F32 and 73 F16 tensors from the original shapes and hypothesizing one removed position row, gives 235526400 aligned payload bytes. Subtracting this from 242360000 predicts data start **6833600**. This is a conditional locator, **not an observed offset**.

A small falsification probe could:

1. Read the original first 8 bytes, then its header with a 64KiB cap, and position rows0–4 using the actual header offsets.
2. Read the GGUF 24-byte preamble and at most128KiB immediately before the predicted data start. Parse and validate all197 tensor descriptors, unique names, tensor shapes/types, 124/73 type counts, nonoverlapping aligned offsets, and the actual aligned directory end. Stop if that validation fails; do not expand into a full asset download.
3. Read converted position rows0–3 at their parsed absolute offsets. Compare all384 values against the corresponding original rows and against original rows1–4, using the stored dtype and its rounding.

Every response must be HTTP206 with exact requested Content-Range, matching known total size and bounded Content-Length; refuse HTTP200 and oversized/error bodies before consuming them. Permit HTTPS-only redirects and use a cumulative **2MiB maximum received-byte budget**, including headers/index/rows. The planned ranges are approximately220KiB if the locator validates. No inference is needed. A partial read cannot independently recompute the recorded full-file SHA; this limitation must remain explicit. Any row-offset finding would establish only a conversion mechanism, not retrieval quality improvement or Android acceptance.

## Isolated probe implementation and local checks

The approved implementation is `.github/probes/e5-position-range.py`, with the independent path-filtered workflow `.github/workflows/e5-position-range.yml`. Its new paths are outside the Android engineering build triggers. It validates the complete197-descriptor directory before using any converted tensor offset, refuses unvalidated locator guesses and saves blocked outcomes as evidence.

Local checks: Python bytecode compilation and **12/12 network-forbidden protocol/parser/row-comparison unit tests passed** via `.github/probes/e5-position-range.test.py`. Tests include HTTP200 without a body read, incorrect response bounds/encoding, the cumulative byte cap, redirects, malformed descriptor names/shapes/types/offsets, exact row comparison and F16 rounding. They use synthetic rows and the saved tensor inventory. No remote tensor request was made locally. Actual row values and the hypothesis remain **NOT TESTED** until the isolated workflow executes after publication.

## Separate erratum: historical Q8 lexical aggregate

The Q8 `actual-results.json` records `ar-dry.lexical_hit1:true`, although its highest recorded lexical Jaccard score is0. The current evaluation script requires a positive score. Under that rule this case is false and the saved lexical aggregate would be **0/4**, rather than the historical1/4. The historical artifact was not altered; semantic0/4 is unaffected. This is a stale lexical metric, not a neural-retrieval repair.

## Executed result — supersedes NOT TESTED above

Run46382687271/job141725316208 completed successfully from source f3234e88656049db76d435387310a0d982ad27ea. Artifact15359821332, ZIP SHA256 `da85e0a912386436e7a2de331f6fa25262013add856fb8b3ad4be54bba341986`. All197 tensor descriptors validated. Four converted rows match original rows1–4 in1536/1536 F32 values (zero difference); same-index comparison matches0/1536 values. Received167384 bytes total, zero model inference/full-file downloads. Structured result: `e5-position-result.json`.

The shifted tensor values are now observed. The converter revision actually used by the third-party publisher remains unknown; the finding does not prove retrieval degradation is solely caused by this mechanism. The pinned current converter confirms distinct BertModel and XLMRobertaModel position handling. An isolated corrected conversion must preserve the saved original BertModel absolute positions while using the appropriate tokenizer, then compare embeddings against the original implementation before evaluating retrieval on held-out cases. Do not relabel511 as512 without restoring the missing tensor row.

No valid full original/candidate model or embedding binary exists in the recovered workspace. No redundant weight download, application-model change, semantic PASS, scientific PASS or Android acceptance is claimed. The completed row comparison must not be rerun.
