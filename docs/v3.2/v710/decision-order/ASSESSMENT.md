# Decision JSON example order — controlled development probe

**FAIL; candidate NOT ADOPTED. Gate02 remains FAIL. Production untouched.**

## Concrete discrepancy and isolated change

The application decision prompt example serialized `response_segments` before `next_tools`, whereas the native decision GBNF requires `next_tools` before optional `response_segments`. Only the example object's key order was changed in an isolated module. All surrounding instructions, template, sampling, token cap, grammar, validation, memory and actual model binary stayed unchanged. The exact two-key reorder is preserved in `candidate.patch`. No answer, keyword-based bypass or weakened validation was introduced.

The two existing development preference/correction fixtures were reused once each with real cached Qwen3.5-2B native generation and actual `startConsultation`/`advanceConsultation` validation. The earlier baseline outputs were reused rather than rerun. Native binary SHA256 is identical to that baseline. Synthetic plan routing/previous clarification remain explicitly labeled; this does not prove autonomous planning. Actual app runs create new session/context fact IDs, so this comparison is not byte-identical apart from the example order. It is not a final held-out acceptance test.

## Actual outcome

| Case | Real output | Actual application outcome | Judgment |
|---|---|---|---|
| Preference only; small package/gel; no recommendation now | Produced a nonempty response segment, but called gel `القوام الجليد`, cited user context as scientific inference, and requested another context tool to find suggested products despite no recommendation request. | The duplicate context-tool request was rejected; another model repair request remained at the one-call probe cap. The invalid semantic answer was not delivered. | FAIL |
| Yemeni correction; large instead of small; preserve gel; no recommendation now | Empty decision, including empty response segments. | Validator requested repair with `empty_decision`; no accepted final answer. | FAIL |

There were exactly two real calls, both `finish_reason=stop`: 336 output tokens and69 output tokens. The first now includes a response segment, but one invalid segment is not comprehension or acceptance. This example-order alignment did not resolve user-context/scientific-authority confusion, lexical failure, unsolicited tool planning or empty final decisions. No production change is justified by this probe. It also cannot prove that example ordering has no effect under every other task/model.

## Evidence and reproduction

`protocol.json`, `identity.json`, `native-requests.jsonl`, `native-responses.jsonl`, `validation.jsonl`, `results.jsonl` and `assessment.json` retain prompts, outputs, metrics and exact application outcomes. `probe.mts` is the bounded actual app/model harness. The candidate module was removed after execution; production SHA256 before/after matches. Recreate only if a new engineering hypothesis warrants repetition:

```bash
patch --output=server/src/intelligence/.probe-order-orchestrator.ts server/src/intelligence/orchestrator.ts < docs/v3.2/v710/decision-order/candidate.patch
node --no-warnings --import tsx docs/v3.2/v710/decision-order/probe.mts
```

The referenced cached binary/model paths are in the protocol and require the existing verified cache. No weights or dependencies were downloaded, and no native rebuild occurred for this probe. Host latency is not Android performance; concurrent engineering work also precludes controlled performance ranking.
