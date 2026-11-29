# Read-only Qwen3-4B-Instruct-2507 template decision

**No newly demonstrated template defect; do not download or rerun this candidate on the wrong-thinking-prefix hypothesis.** No model call, model download, workflow or production change occurred during this inspection.

## Actual preserved evidence

`docs/v3.2/v68-core/qwen3-4b-instruct-2507/comparison-metadata.json` explicitly records:

> template_source: original-tokenizer_config.json
>
> template_adaptation: same production system/user; remove Qwen3.5 closed think prefix for non-thinking Qwen3 Instruct

Its SHA256 is `95aae0c5f4e4a275dc6a707874663b49b41edf1a20e6ca601ab26e1784299f87`.

The saved original Qwen tokenizer template finishes its `add_generation_prompt` branch with `<|im_start|>assistant\n`; it does not append the Qwen3.5 closed-thinking block. Full source-file SHA256: `a62ff0a2472a0fa1b8eaabcb57c59b58afa42a22831dc141400b6e0cf2b65ce3`.

All **three actually saved planning requests** in `candidate-plans.jsonl` and **both actually saved raw controls** in `raw-diagnostic-control.jsonl` end with exactly `<|im_start|>assistant\n`, with no `<think>` in the final assistant suffix. The planning user text still contains literal `/no_think`; the raw controls do not. A remaining literal instruction string is not evidence that the wrong closed-thinking template was used, nor a demonstrated semantic cause.

- `candidate-plans.jsonl` SHA256 `98e03e4df12ecbd5169be7101c045216446beb449aff1c66bd680d0c346e72e2`.
- `raw-diagnostic-control.jsonl` SHA256 `a74a61e40d0e73fbc25b279b2c5e4f1db286ab03814b7865183660f46082600b`.
- Actual loader stderr identifies architecture `qwen3`, model `Qwen3-4B-Instruct-2507`, GPT2 tokenizer and EOS151645. This is not Qwen3.5's248046 EOS; no model/tokenizer-ID mismatch was found in these retained records.

The raw follow-up control did understand rapid onset over half a month, but generated unsupported medical-cause suggestions and was explicitly not scientifically validated or consultation-accepted. The planning outputs still had semantic defects, including empty/mismatched fields and repetitive queries. Correct template adaptation therefore already coexisted with failed quality; replacing it with server/Jinja alone is not an established cure.

## Limits and rerun decision

The original official template's branch and saved actual prompts were inspected directly. A fresh full Jinja execution was not performed: the optional Jinja2 runtime is absent and no dependency was downloaded merely to repeat a proven suffix adaptation. File hashes, exact template tail, per-request tails and prompt hashes are retained in `qwen3-prior-template-proof.json`. This is not a newly reproduced inference result.

`docs/v3.2/v70-resumed-parity/RESULT.md` later demonstrated exact tokenization/prefill/logit and64-step sampler parity for a controlled **Qwen3.5-2B** prompt. It is not a Qwen3 candidate result and is not silently generalized to all initialization/defaults or later decoding steps. It also records that official nonthinking sampling controls were already tried without fixing understanding. No new Qwen3-specific batch/default/tokenizer defect was demonstrated here.

The native tool-call XML/training contract differs from the application's custom multi-field planner, but that distinction is already documented in saved templates and earlier contract investigations. A separately justified future tool-contract experiment would need a concrete, previously untested controlled hypothesis. It must not be presented as recovering an uncorrected Qwen3 nonthinking prefix, or as sufficient reason to repeat the prior raw comparison. **On this read-only evidence, no new Qwen3 download, broad server comparison or model promotion is recommended.**
