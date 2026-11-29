# Licensed source abstracts — bounded implementation

Existing deep research deliberately returns bibliographic metadata only. This additive module retrieves one eligible source abstract through the official Europe PMC REST service. It does not infer clinical findings from titles, synthesize outcomes, approve claims or assert that absent retraction flags prove integrity.

Official copyright and API pages were read: https://dev.europepmc.org/Copyright , https://dev.europepmc.org/RestfulWebService and https://dev.europepmc.org/downloads/openaccess . REST is a permitted automated retrieval channel. Each article's actual licence must govern reuse; open access alone is insufficient. This implementation admits only matching CC-BY or CC0 terms; other licences, including potentially reusable licences requiring additional obligations, remain unsupported.

The API first retrieves exact MED PMID metadata and checks expected DOI, status flags and PMC identity. A bounded fullTextXML request then independently checks article-meta PMID/PMC/DOI/title and the explicit article permission URL. Only an abstract is returned with paper title, author attribution, canonical source, exact licence URL/version, retrieval time and SHA-256. The text is labelled untrusted/unreviewed; scientific_conclusions and approved_claim_ids remain empty.

Source bytes reside only in the existing namespaced knowledge_cache. Offline reuse reparses the core/XML and checks age, identity, licence and local checksum. Known local retraction/correction/cross-index flags override an otherwise valid cache entry. This local checksum is corruption detection, not a remote-signature attestation or a guarantee against future retraction. No new migration or approved knowledge row is written.

Real Response bodies are read incrementally with a byte limit and fatal UTF-8 decoding; overflow/cancellation cancels the reader. Legacy FetchLike transports exposing only text() own their allocation; a post-read byte bound remains for those adapters. There are at most two official requests per document, bounded deadline and daily reservations. No caller URL is accepted.

Focused actual parser/SQLite/cache/stream tests:12/12 PASS. The licensed XML success cases are synthetic, not scientific or live acceptance. A single actual official core request for existing seed PMID39113291 confirmed a non-eligible cc by-nc-nd / non-OA record; its abstract was not persisted. No successful live positive licensed XML request or model reasoning is claimed.

Integration entry: fetchResearchFindings(db,{pmid,doi?},{fetch,online,signal?,timeoutMs?,nowMs?,sleep?}). Root owns authenticated strict HTTP route and the review-only UI. This slice does not complete deep-research synthesis, semantic RAG or qualified evidence review.

## Bounded positive live attempt

Root later authorised one generic niacinamide/CC-BY/OA discovery query and a single selected article attempt. The first returned record was selected without judging its cosmetic conclusions: PMID43075152, PMC13791465, DOI10.1039/d6ra05909k. Native Node24 fetch used the runtime proxy and streaming response path. The module parsed HTTP200 core metadata, then attempted fullTextXML; the overall30second deadline fired before an XML response arrived. It returned cancelled_or_deadline with documentnull and two attempted requests, not a false success. No retry or second candidate was used; no positive XML/live cache or scientific acceptance is claimed. The discovery retained bibliographic metadata only, not the returned abstracts. Details are in research-findings-live/.
