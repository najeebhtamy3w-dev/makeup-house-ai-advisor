# Direct SAF text model slice — PARTIAL / NOT DEVICE ACCEPTED

- Default import remains verified INTERNAL_IMPORT. Source is never removed; successful internal imports survive USB disconnect/restart.
- Explicit model-only DIRECT_READ_TO_NATIVE_RAM selection uses read-only ContentResolver PFD, seekability check, exact trusted manifest size/SHA-256/GGUF, held /proc/self/fd path, separate JNI load entry. No internal runtime file is created or silently restored in this mode.
- Pinned llama b1b770d90d94cad9e9ea5b993bdbc383a522fb28: load_mode NONE disables use_mmap; lazy_mode OFF is also mandatory because lazy tensors can map even with load mode NONE. Both are explicitly set only for direct loads. Normal loader remains mmap and backward compatible.
- Source is hashed again after native load before loaded=true. Selected source is required on future load/restart; reconnect errors do not imply deletion. A held descriptor owns the opened inode, including while provider pathname changes. Detaching during load must produce failure; detached generation acceptance requires actual hardware tests.
- Conservative RAM guard requires currently available physical RAM >= model bytes + 2304 MiB and rejects unknown measurement/low memory. This is a guard, not a successful-inference guarantee.
- Native unload runs before descriptor close on deactivate/remove/pause/destroy/trim; cancellation requests do not close the descriptor while native code can use it. Internal imports and source files are not deleted during mode changes. Existing retained internal model bytes remain visible separately.
- Direct projector is explicitly NOT_SUPPORTED. Vision projector remains verified internal import. No claim of SAF mmap or complete direct multimodal acceptance.

Validation so far: npm run typecheck PASS; node --check web/js/views-local-ai.js PASS. Focused DirectAssetLeaseTest added for actual host descriptors/provider dispatch, inode retention/close/reopen, post-load source mutation, exact size and cancellation; NOT RUN here (JDK/Maven unavailable). Host simulation is not Android device acceptance or real inference.

Required next gates: compile native host and Android JNI/Java with exact pinned llama source; run new provider tests; actual approved-model direct-FD generation (no canned output); Android device USB detach/reconnect, revoked grant, nonseekable provider, source races, pause/trim/destroy and reboot/reload. Overall remains PARTIAL until these gates have real evidence.

CI additions: scripts/ci-v32-build.sh now runs only the new DirectAssetLeaseTest before Android compilation, retains its log/reports, and compiles mh_runtime on Host from the same SHA-256-checked pinned llama source before the normal Android JNI build. This wiring is not evidence that the pending run passed. Status distinguishes persisted grant/source stat availability from full cryptographic verification; missing grant/source while unloaded reports source_reconnect_required.

CI run 46295511257 failed during fixture setup (DocumentsProvider MANAGE_DOCUMENTS missing); four tests errored before source operations, Android/native build not reached. Fixed fixture using the existing provider harness permission contract; no production permission widened. Failure artifact 15324355752 retained.
