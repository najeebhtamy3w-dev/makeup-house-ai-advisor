# Gradle Central recovery — mirror-only bounded verification

Primary documentation inspected2026-11-30: Google Cloud's [Java buildpack documentation](https://docs.cloud.google.com/docs/buildpacks/java), section “Google Cloud hosted Maven Central mirror”, explicitly documents `https://maven-central.storage-download.googleapis.com/maven2/` for Maven and Gradle. The [mirror's own index](https://storage-download.googleapis.com/maven-central/index.html) discloses that it is not an officially supported Google product and is periodically synchronized. This is a Google-hosted/documented mirror, not a claim of an SLA-backed supported service or instantaneous sync. `repo1.maven.org` is an ordinary Central endpoint, not this independent Google-hosted route.

Failed engineering run46429223534/job141884176000/sourceabf547 completed407 software tests and native Host checks, then failed during Gradle dependency resolution with HTTP429 before any new APK. Read-only saved-job-log recovery found46 unique exact `.pom` URLs at Central. No dependency version, TLS policy, model or application behavior change is justified by this transport failure. The previous provider dependency Retry-After boundary2026-11-30T17:28:32Z remains separately blocked; this probe never queries that origin, polls Central, retries429, or runs provider tests.

`.github/probes/gradle-central-recovery.py` freezes eight representative exact failed release POM paths covering Kotlin, Apache HTTP, commons-io, ASM, BouncyCastle, protobuf, Gson and Guava. In authorized CI only it performs bounded HEAD/GET requests at the single documented Google-hosted mirror, verifies XML coordinates where literal, and compares the fetched POM with `.sha256` or `.sha1` from the same mirror. It refuses redirects, compression, unexpected status, missing/oversized lengths, entity declarations and checksum mismatches. Request cap32, POM cap64KiB, total response-body cap528384bytes and wall cap180seconds. A429 records Retry-After without reading its body and stops immediately. Earlier verified samples and request records survive later failures.

Same-mirror checksums establish consistency, **not independent publisher authenticity**. A preexisting independently trusted SHA256 manifest may be passed with `--trusted-checksums-json`; without one, each result explicitly reports `NOT_PROVIDED`. Do not silently query blocked Central to obtain an “independent” checksum, treat a Google mirror checksum as independent, disable TLS checks or change dependencies to make a probe pass.

Invocation after parent publishes its separate recovery workflow:

```sh
python3 .github/probes/gradle-central-recovery.test.py
python3 .github/probes/gradle-central-recovery.py --output artifacts/gradle-central-recovery
```

Preparation only was performed locally: network-forbidden protocol tests, `--validate-only`, bytecode compilation. No POM request or build was run locally; no mirror reachability or APK success is claimed until actual CI evidence arrives.

## Cache/repository implementation recommendation for the parent

The current engineering workflow restores only the branch-scoped Debug signing cache and `~/.m2/repository` for provider Maven tests. It has no Gradle dependency cache; Gradle normally resolves from `~/.gradle/caches`, not that Maven directory. Add separate cache identities for public `~/.gradle/caches` and `~/.gradle/wrapper`, with keys covering OS, JDK21, Gradle8.14.3 and relevant Gradle dependency declarations. Save recoverable public dependency bytes after failure as well as success with unique run-specific keys; immutable cache keys cannot be updated. Exclude locks and `gc.properties`; do not cache the whole user home, signing keys, credentials, project data or private Gradle properties. Verify existing build-script/cache paths instead of duplicating active downloads.

An isolated CI init script can replace only Maven Central URL declarations with the documented HTTPS Google-hosted mirror, including buildscript repositories and subprojects. Leave Google Android Maven, dependency coordinates/versions, checksum/trust checks, repository content filters, SDK/NDK, signing and application source unchanged. Do not fall back automatically to the rate-limited Central origin during the protected Retry-After window. A missing artifact at a periodic mirror is a transparent blocker, not permission to select an unofficial mirror or alter a version. Cache/repository changes and reuse of already407-passing verification artifacts are owned/coordinated by the parent; this task does not edit those files.
