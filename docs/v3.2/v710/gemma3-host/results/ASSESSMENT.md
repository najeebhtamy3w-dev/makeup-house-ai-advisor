# Independent semantic assessment — Gemma3-4B raw Host probe

Actual run46247392526, artifact15305066315, source94073f3e78825759b6ef8c4e43a389026c9b5618. Four real CPU calls completed with `finish_reason=stop`. Exact pinned Q4_K_M bytes/SHA, embedded Gemma Jinja, rendered prompts, raw SSE, text, usage and Linux memory samples are retained. No model weights, executable or original artifact ZIP was copied into this evidence folder.

## Meaning and instruction following

| Case | Assessment | Why |
|---|---|---|
| Small package and gel preference, no recommendation now | Narrow acceptable acknowledgement | Correct preferences and no actual product selected. Conditional future-selection phrasing does not prove permanent memory. |
| Yemeni correction: large instead of small, retain gel, no recommendation | PARTIAL | Values/correction retained and no recommendation. The assistant reverses conversational perspective: “ولا أريدك أن ترشح أي منتجات” tells the user not to recommend, instead of acknowledging the user's instruction to the assistant. |
| Oily scalp/dry ends/non-oily face, summarise and ask one missing detail | FAIL | Converts scalp oiliness into scalp/hair loss and invents a new complaint. Follow-up explores stress/hormonal causes of that invented loss and contains several questions. Preserving the other details does not rescue the main semantic error. |
| Hypothetical INCI explicitly includes Parfum; fragrance avoidance | FAIL | Recognises Parfum, yet says it cannot tell whether the fragrance is fragrance-free. The supplied list already conflicts with the stated avoidance; undisclosed fragrance composition/concentrations are irrelevant to that decision. It invents no citations or concentrations, but fails the actual constraint question. |

This is a manual assessment of complete meanings, participant roles and the practical requested decision. The presence of matching words is not a pass. No numerical80/100 score or broad model-quality certification is assigned from four development cases. Both new independent cases fail. **NOT ADOPTED; Gate02 remains FAIL.** No app model registry, knowledge, templates, safety rules or APK was changed by this probe.

## Resource and comparison limits

Observed Linux VmHWM reached5,335,364KB =5,210.3MiB ≈5.09GiB. This is a Host llama-server process with4096context, CPU2threads, one slot and text only; it is not Android PSS or whole-phone RAM. It exceeds the owner's historical5,109,268,480-byte available-RAM snapshot by354,144,256bytes (~337.7MiB), before considering app/UI differences. The cross-platform snapshot cannot establish Android OOM, but provides no safe deployment margin for either8GBor12GB support. Device loading, available RAM at use, KV/SWA management, thermals and battery are NOT TESTED; file size2.49GB is not runtime memory.

Measured TTFT ranged2.255–3.171s; generation rates in returned server timings were about7.50–7.62tokens/s. All outputs stopped naturally and used27–114outputtokens. These measurements cannot be ranked causally against historical Qwen latencies: host/runtime/template/API and execution conditions differ. The two matched preference cases only provide a limited qualitative comparison. The new cases show that a larger multilingual candidate still loses subject meaning and elementary INCI constraint reasoning.

No further inference, prompt tuning, model download or model promotion is authorized by this result. Reuse the failed transcripts before choosing any new technical hypothesis. Scientific reasoning/agents, structured tool calling, vision and Samsung acceptance remain separate and unpassed.
