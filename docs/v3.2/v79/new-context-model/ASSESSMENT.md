# New context-authority seam — actual Host model investigation

Source `952972cc9a6979b650870f174820f49645c290bc`, cached Qwen3.5-2B Q4_K_M. The current application C++ files (`runtime.cpp`, `vision.cpp`, `session.cpp`) were compiled/relinked against already cached pinned llama.cpp static libraries. No weights or runtime dependencies were downloaded; no large llama rebuild occurred. The binary includes the new `context` segment enum. Identity and exact compile command are preserved.

## Scope and protocol

Two new development cases asked for a preference acknowledgement, and a Yemeni correction of package size while retaining gel texture and declining product recommendations. These cases were not the earlier frozen dialogue benchmark. Four initial calls exercised the actual `startConsultation`/`advanceConsultation`, real context-retrieval tool, current native decision grammar, actual generated JSON and actual validator. **Plan routing and the preceding assistant clarification were explicit synthetic fixtures.** This does not prove autonomous planning, main UI behavior, JNI, Android or Samsung acceptance.

A separate isolated prompt candidate replaced the generic scientific/product decision instruction only when all observations were context-only user testimony. It requested natural Arabic `context` segments with exact user IDs, no scientific authority and no unsolicited product search. Two controlled calls (one per same case) were authorized, with no retry. Production was never edited. Both failed, so the candidate is **NOT ADOPTED**.

Finally two matched raw dialogue calls used the same new user requests with `task=diagnostic`, no JSON grammar, tools or orchestrator. This raw system prompt requested natural Arabic and context fidelity, but **did not explicitly specify the cosmetic domain**, unlike the application decision prompt. Therefore it is a diagnostic control with a material system/domain confound, not a pure causal ablation of structured output or a model-wide capability score. The initial investigation used eight real native calls, all with `finish_reason=stop`. The later domain-only control below added two calls, bringing the total to ten: nine stopped normally and one reached the 256-token cap. No empty or truncated native generation was mislabelled as a semantic success.

## Actual results

| Route | Preference acknowledgement | Correction acknowledgement |
|---|---|---|
| Current application decision, 2 calls/case | FAIL: model initiated an unwanted local product search, used context as inference evidence, omitted a context answer. Second output changed gel to “القوام الجليد” and inferred availability from an empty search. Validator refused scientific use of user context; after the bounded probe cap it was still `request_model`. No accepted final answer. | FAIL: treated explicit “large instead of small” as unresolved conflict, requested a duplicate context tool, then produced an empty decision. Application transparently fell back with `empty_decision`. |
| Isolated context-only prompt, 1 call/case | FAIL: empty `response_segments` and decision; validator requested repair for `empty_decision`. No retry allowed. | FAIL: same empty decision; no accepted final answer. |
| Raw dialogue, 1 call/case | FAIL under this prompt: “قوام جليدي (Ice Cream)” with dairy/nuts and proposed product searching despite the no-recommendation request. | PARTIAL: correctly retained large instead of small, gel texture and no new recommendations, but invented a delivery/fulfilment role (“توصيل طلبك”) and asked an unnecessary product question. |

These judgments concern meaning and behavior, not keyword counts. No numeric score or broad Gate02 PASS is assigned.

## What the evidence supports

The new authority contract does prevent user testimony being used as scientific support, but merely admitting a legal `context` segment did not cause this baseline model to produce one in these cases. The generic decision prompt's ranking/research emphasis is a plausible contributor; the narrower alternate instruction alone did not solve the failure and must not be adopted on this evidence. Raw correction handling was materially better in one case, while the other raw answer also failed. The experiment does not distinguish all causes (model limits, prompt/domain framing, grammar pressure, history serialization). It does not establish a need to change baseline model or repeat already completed model comparisons.

Gate02 remains FAIL. No production model/prompt change is justified by this slice. Next work should preserve the raw outputs and investigate a specific new hypothesis rather than retrying this candidate or adding rules/answers for these examples.

## Reproduction and artifact notes

- `probe.mts`: actual start/advance decision probe with synthetic plan fixtures; raw requests/responses and validation outputs are retained at this directory root.
- `context-only-candidate.patch`: exact isolated prompt candidate. To reproduce the experimental module without editing production: `patch --output=server/src/intelligence/.probe-orchestrator.ts server/src/intelligence/orchestrator.ts < docs/v3.2/v79/new-context-model/context-only-candidate.patch`, run `probe-after.mts`, then remove the temporary module. Do not adopt the candidate.
- `after/`: candidate protocol, requests/responses and validation results.
- `raw-control.py` / `raw-control/`: two raw requests, answers and runtime metrics.
- All source conversations are synthetic fixtures, not owner personal data. Trace/ticket IDs are ephemeral local test data.
- Cached model size matched the pinned baseline manifest. A redundant full-weight hash was not performed; this probe reuses previous cached-asset verification and does not independently reattest its hash.
- Source-side test symlink reused existing `node_modules`; it is not an application or dependency source change.

## Final confound resolution: cosmetic-domain role only

Root authorized exactly two further raw calls to resolve the explicit missing-domain confound. `raw-control-domain.py` is identical to `raw-control.py` except for its output directory, protocol description and the single prepended application role sentence: “You are a local scientific cosmetic assistant for employees. No prices/budget/sales/medical diagnosis/drug prescriptions.” User/history framing, native binary, cached model, greedy sampling and 256-token cap stayed identical. No repairs, tools or production changes occurred.

| Same new case | Raw without explicit domain | Raw with application cosmetic-domain role |
|---|---|---|
| Preference acknowledgement | Misread gel as Ice Cream, mentioned dairy/nuts and proposed searching. | Correctly read Gel and cosmetic scope, but claimed a selected product group had already been provided, proposed unsolicited options and repeated generic skincare rows until `finish_reason=length` at 256 tokens. **FAIL.** |
| Explicit Yemeni size correction | Correct large instead of small and retained gel/no recommendation, but invented a delivery role. | Correct large instead of small, retained gel and no current recommendation. Asked an optional offer of general ingredient/benefit information without claiming a search, delivery or actual product availability. **This output satisfies the narrow semantic acknowledgement criteria**; it is not persistent-memory, application integration or broad dialogue acceptance. |

The matched single-variable comparison shows the cosmetic-domain sentence changed lexical interpretation and removed the invented fulfilment role for these two deterministic outputs. It did **not** solve instruction following, fabricated action claims or completion in the first case. Domain omission was a genuine confound, but is not a sufficient explanation of the intelligence failure. The application decision probe already had this domain role and still failed both cases. No baseline model change, prompt adoption, broad Gate02 PASS or numeric intelligence score follows.

All ten calls are finished; no further inference is running. `raw-control-domain/` preserves exact prompts, raw outputs, finish reasons and timing. This controlled slice is development evidence, not a held-out benchmark.
