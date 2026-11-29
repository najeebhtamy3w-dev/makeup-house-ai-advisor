# JATS recovery from actual source

Dev9 CI46223796122/build d31b91c9 succeeded, signature matches dev8. Its separate live source probe reached both official endpoints but returned identity_mismatch, never false success.

Actual XML for PMID43075152/PMC13791465 uses `pub-id-type=pmcid`, nested explicit CC-BY3.0 license ext-link, and typographic en-dash in the title versus metadata hyphen. Initial parser admitted only pmc, a license-element href and literal dash equality. New regression reproduced failure.

Support now admits pmc/pmcid aliases only when all present canonical PMC identifiers match the core record; all PMID/DOI checks remain. A unique explicit permitted licence URL may occur in the license element or its nested URI ext-link; conflicting links remain rejected. Title comparison normalizes typography only after exact identifier checks. No fuzzy source merge or review promotion.

14/14 focused tests and364/364 regression PASS; TypeScript/mobile build PASS. Actual downloaded article bytes passed the module and offline cache with zero network requests under explicitly labelled recorded-response replay. Host live Node transport still hit the XML deadline; this replay is not claimed as live module transport. Dev10 CI reruns the bounded actual live transport from its independent environment; result must be reported separately.

No clinical efficacy/safety, model, OCR/VLM or Samsung acceptance is inferred. Full source XML stayed in scratch; persisted abstract output retains source, author attribution and explicit CC-BY3.0 terms.
