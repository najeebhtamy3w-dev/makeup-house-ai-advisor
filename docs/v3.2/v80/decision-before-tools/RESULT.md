# Validate decision content before follow-up tools

## Evidence and new falsifiable defect

The preserved actual Qwen V7.9 decision trace (`docs/v3.2/v79/new-context-model/validation.jsonl`, first preference case) contains a generated decision using user-context testimony as an inference premise while asking for a product search. The application executed that search and issued another model request; it rejected the invalid authority only on a later decision. No old inference or model comparison was rerun.

Current source demonstrated the cause directly: `advanceConsultation` called `runTools` and returned whenever `next_tools` was nonempty, before `validateDecision`. That bypassed all populated decision-content checks, including the capability dialogue's explicit no-tool-loop rule. Invalid content could therefore change observations and spend tool/inference budget before correction feedback.

Hypothesis: applying existing decision-content validation before follow-up tool execution prevents these invalid decisions from consuming a tool, while retaining legitimate incomplete retrieval-only decisions. This is a concrete orchestration/authority defect, not a claim that an extra guard understands Arabic or fixes the model's raw failures.

## Small production change

Only `server/src/intelligence/orchestrator.ts` changed:

- Validate the parsed decision before considering `next_tools`.
- Permit a valid tools-only intermediate decision to omit a final answer; all populated evidence, product, safety, clarification and context fields still pass existing validation.
- Reuse the checked result for final rendering.

No prompt, model, grammar, schema, memory update, fixed answer, keyword route or evidence standard was changed. Existing bounded repair, tool tracing and rollback remain in place.

## Actual software verification

New `tests/decision-before-tools.test.ts` runs real `startConsultation`/`advanceConsultation`, real SQLite and actual read-only local tools, using explicitly synthetic model JSON:

| Case | Before | After |
|---|---|---|
| User context used as scientific inference plus follow-up search | FAIL: search executes | PASS: rejected before search; bounded retry/fallback trace contains only original context tool |
| Fabricated claim plus follow-up search | FAIL | PASS |
| Unsafe context response plus follow-up search | FAIL | PASS |
| Capability dialogue tries follow-up search | FAIL | PASS |
| Legitimate tools-only intermediate decision | PASS | PASS |
| Empty final decision still requires bounded repair | PASS | PASS |

Focused suite after integration: **55/55 PASS**, including existing context-authority, memory update, orchestrator and unified-core checks. TypeScript server/mobile typecheck: **PASS**. Diff check on production/test files: **PASS**. Logs are preserved alongside this report.

## Limits

No model invocation, model download or Samsung test occurred for this repair. The actual earlier model trace establishes the pre-existing sequence; the fresh synthetic regression proves the repaired contract. Semantic improvement after earlier feedback remains unmeasured. Gate02 stays FAIL, and no other intelligence/device acceptance is upgraded. Root owns full integration regression, checkpoint, remote verification and any subsequent APK delivery.
