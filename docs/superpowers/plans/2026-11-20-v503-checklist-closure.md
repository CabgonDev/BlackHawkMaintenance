# v5.0.3 checklist closure

## Objective

Close every App v5.0.3 item in `AUDIT_VERSIONED_CHECKLIST.md` with reproducible evidence, while preserving the release artifact outside the repository and keeping the existing OTA channel on v5.0.2 until v5.0.3 is accepted.

## Work items

1. Verify the v5.0.3 source, signing, release build, and same-device recovery changes without touching unrelated local work.
2. Complete negative continuity coverage with deterministic server-side tests for mismatched, missing, stale, and unsupported authentication proofs.
3. Harden reproducibility: ignored generated diagnostics, documented memory/R8 settings, Gradle dependency verification and locking, SBOM generation, compatible Android/Kotlin/KSP/Room/Java toolchain, pinned Python, and PDF/JitPack dependency review.
4. Validate a clean temporary checkout with `git clean -ndX` and confirm only ignored generated output is removed.
5. Update only the App v5.0.3 checklist rows after fresh command evidence, then re-run the relevant tests and release build.

## Verification gate

- `:app:testDebugUnitTest` and a signed `:app:assembleRelease` pass.
- JavaScript syntax and Functions negative-path tests pass.
- Dependency verification, lockfiles, SBOM, wrapper checksum, and toolchain reports are present.
- APK version, bytes, SHA-256, and release certificate are recorded.
- No generated APK, mapping, symbols, or metadata is tracked.
- Checklist contains no unchecked App v5.0.3 rows unless an external service operation is explicitly documented as blocked.
