# Granite 3.3 2B isolated Host development probe

Status: PREPARED, NOT EXECUTED. No weights downloaded locally. No promotion.

Hypothesis: IBM reports Arabic among 12 trained languages and enterprise RAG, extraction, instruction and function calling capabilities. Its official 2B Q4_K_M distribution may fit the Android 8/12 GB target better than rejected 4B candidates; this is a hypothesis, not measured Android evidence.

Official GGUF: ibm-granite/granite-3.3-2b-instruct-GGUF revision 7cdf86ccd1f1bb3491c9b7017b033f2e51367397; granite-3.3-2b-instruct-Q4_K_M.gguf; 1545303328 bytes; SHA256 ac71e9e32c0bea919b409c5918f69ca74339854b0319c5065e4e9fb6d95c4852. Official API metadata snapshot and Apache 2.0 license accompany the manifest. Upstream lists no standalone NOTICE; local notice explicitly records provenance.

Runtime b1b770d90d94cad9e9ea5b993bdbc383a522fb28, archive SHA256 ae8556670b17c25931cd39eb7c95617650eaf6091bbcff206750583ddde1acb4. Source src/llama-arch.cpp contains granite architecture. tools/server/server-common.cpp forwards arbitrary chat_template_kwargs; common/chat.cpp merges those kwargs into Jinja. Official template tests `thinking`; explicit boolean false is supplied through CLI and each request. Actual embedded template must match the official metadata exactly and all rendered prompts must end in the native assistant prefix before generation. No injected ChatML or closed-think wrapper.

Exactly the existing four frozen gemma3-cases.json cases, unchanged: two reused development questions and two previously frozen unseen questions. Greedy temperature 0, seed 42, maximum 256 tokens, 4096 context, two CPU threads, one parallel slot, maximum four actual generation calls. No repair, retuning, numerical score/PASS or full holdout claim. /props and /apply-template are non-generation inspections.

25-minute CI job and 22-minute script deadline. Build/validate runtime before downloading a single new candidate. Exact SHA model cache retains Apache license/provenance. Native runtime cache retains binary, dependent shared libraries and MIT license, keyed by pinned source/flags/architecture/runner and CPU features. No previous model downloads; no keys, paid services, external inference, user data, APK or app/registry changes. Inference binds 127.0.0.1 only.

Artifacts preserve raw SSE, parsed responses, usage, TTFT, stop reason, server identity and Linux VmHWM. Host memory/performance and raw model output do not establish Android/JNI/planner/agent acceptance. Existing Qwen, Phi and Gemma findings remain unchanged.
