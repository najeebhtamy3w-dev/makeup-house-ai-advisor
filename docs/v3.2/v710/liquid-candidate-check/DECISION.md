# Liquid family bounded read-only candidate check

**No weights downloaded, inference run, workflow edited or app model changed.** Only two actual checkpoints were examined: LFM2-2.6B and LFM2.5-1.2B-Instruct, plus the latter's official GGUF asset metadata. No wider model search/tournament.

Both official cards explicitly include Arabic. The more bounded conditional candidate is **LFM2.5-1.2B-Instruct**: instruction-tuned, hybrid16layers (10short-convolution+6GQA), separate from the Thinking variant. Publisher-reported instruction/tool benchmarks and low-memory edge results motivate a test, not project acceptance. LFM2-2.6B instead describes dynamic hybrid reasoning for multilingual/complex prompts, adding an uncontrolled thinking-budget issue. Neither card proves Yemeni understanding or cosmetic reasoning. The publisher recommends agentic/extraction/RAG and warns against knowledge-intensive use: neither is an autonomous scientific knowledge authority.

## Exact asset and runtime facts

Official `LiquidAI/LFM2.5-1.2B-Instruct-GGUF` revision `8ed288026e23958ad9dfa92d53ed773a8eee7125` has:

| Asset | Bytes | SHA256 |
|---|---:|---|
| Q4_K_M |730895168|`b1b3de114215d9507409a662a501a631095a479a419584e8a2ded6304b19b4f5`|
| Q8_0 |1246253888|`f6b981dcb86917fa463f78a362320bd5e2dc45445df147287eedb85e5a30d26a`|

Only one quantization could be tested after a separate root decision, not both by default. Provider metadata identifies architecture `lfm2`; original config identifies `Lfm2ForCausalLM`. Pinned llama `b1b770d90d94cad9e9ea5b993bdbc383a522fb28` contains `LLM_ARCH_LFM2`, an actual `models/lfm2.cpp` loader/graph and CMake inclusion of all model sources. This is source-level compatibility, **not** actual loading or ARM64/JNI/Samsung acceptance. The official template includes BOS `<|startoftext|>` and ChatML-like role delimiters; EOS is `<|im_end|>`. The Qwen3.5 closed-thinking prefix must not be transplanted. Native Pythonic tool-call output requires safe contract parsing, never evaluation as code.

Publisher memory/speed examples use other hardware and quantization (including S25 Ultra/Q4_0); none is an S22 Ultra result. There is no measured candidate RAM here. Smaller file size makes lower RAM plausible, not proven. Card context32768 differs from config/GGUF128000; a permitted probe should remain4096. Full facts, pins, licence/source hashes and compact pinned-runtime snippets are in `assessment.json` and `pinned-runtime-proof.json`.

## Material licence condition — unresolved

Both pinned licence snapshots are **LFM Open License v1.0**, not unconditional Apache/MIT. Commercial rights depend on the stated US$10M annual-revenue threshold for You/Your Legal Entity. “Commercial Use” includes indirect commercial advantage; naming store-app development “research” does not automatically invoke the qualified-nonprofit research exemption. The applicable legal entity and eligibility have not been verified. No paid agreement/service is activated, no threshold eligibility is assumed, and this is not a legal opinion. **Root/owner must resolve applicable terms before any later use/download under those rights.** Exact licence and attribution requirements must accompany any permitted later redistribution/cache.

## Bounded proposal, not execution authority

If the root separately resolves licensing and authorizes execution, one conditional candidate could face the same four frozen raw questions already used for Gemma, with official embedded Jinja, fixed declared sampling, no prompt repair and retained raw/native metrics. It would test a new Arabic+instruction+memory hypothesis, not assert that a smaller/newer model is better. Any failures, missing constraint conclusions or invented actions remain failures. No numeric80/100 certification, scientific/agent/vision pass, baseline replacement or Samsung suitability follows from this read-only check.

Primary sources:
- https://huggingface.co/LiquidAI/LFM2-2.6B
- https://huggingface.co/LiquidAI/LFM2.5-1.2B-Instruct
- https://huggingface.co/LiquidAI/LFM2.5-1.2B-Instruct-GGUF
- https://huggingface.co/LiquidAI/LFM2.5-1.2B-Instruct/blob/b9d816ab510f9a28dca37cb182e9da8b0226e13c/LICENSE
- https://raw.githubusercontent.com/ggml-org/llama.cpp/b1b770d90d94cad9e9ea5b993bdbc383a522fb28/src/models/lfm2.cpp
