# Downstream consumers

How changes to Brainless reach its consumer mods, chiefly **BTA-Paperwork**
(`../BTA-Paperwork`), and how to verify a change without guessing.

## How Paperwork consumes Brainless

- Paperwork declares Brainless in its `gradle/libs.versions.toml` (`brainless`) and
  resolves it from JitPack (`com.github.Garkatronics-MC:BTA-Brainless`), with an
  exclusive JitPack repository in its `build.gradle.kts`.
- Brainless publishes through JitPack tags: the version lives in
  `gradle.properties` (`mod_version`) and is released as a tag
  (`vX.Y.Z-preN`) on a pushed commit on `8.0`. Brainless's own JitPack build
  uses the repository's Gradle build as-is.
- Paperwork also pins Pathetic and Jackson directly; keep those versions in
  sync with Brainless's `gradle/libs.versions.toml` when bumping them.

## Bumping Brainless in Paperwork

1. Push the Brainless commit (and tag if releasing) first.
2. If JitPack resolves the tag, set `brainless` to the tag in Paperwork.
   JitPack can lag or report `Tag or commit not found: <tag>` for a fresh tag
   even though GitHub has it; when that happens, pin the full commit SHA
   instead (for example `4786370724984ec44fe9101ba520c5b2f01bc6df`). The first
   fetch of a new SHA triggers a JitPack build that can take 1–2 minutes; the
   build status is also visible at
   `https://jitpack.io/api/builds/com.github.Garkatronics-MC/BTA-Brainless/<version>`.
3. Run Paperwork's tests (`./gradlew test` there, or `just test` inside its Nix
   dev shell). Compilation failures list the public API that moved or was
   removed; Paperwork's brain wiring lives in `EmployeeBrain` and its job agents.

## Iterating locally before publishing

- Publish Brainless to the local Maven repo (`./gradlew publishToMavenLocal`) and
  temporarily resolve Brainless from `mavenLocal()` in Paperwork, or use a
  temporary Gradle composite build. Never commit local paths or local-only
  repositories; revert to the JitPack coordinates before committing.
- To avoid breaking Paperwork, verify its build before pushing a Brainless
  change that touches public API.

## When a removed helper is still used downstream

Brainless's own deletion test can call an API dead while a consumer still uses
it. That is a compatibility signal, not a reason to rewrite the consumer: restore
the public helper (for example `Temperament.extend()`, `layerFirst()`,
`declaredDrives()`, `getNodes()` were restored in `5344959` for Paperwork's job
extension composition) and add a Brainless test covering it.

## Related docs

- Paperwork mirror: `../BTA-Paperwork/docs/agents/brainless.md` (maintained by
  that repo's agent).
- Release tags and JitPack builds: check GitHub tags on
  `Garkatronics-MC/BTA-Brainless` and the JitPack build API above.
