# ADR 0006: Environments, diagnostics and release evidence

Date: 2026-12-01 (America/Mexico_City)

## Decision

Production remains `com.cabgon.blackhawk`, Firebase `blackhawk-maintenance`, and the existing Cabgon signing certificate. Version 5.10.0 uses versionCode 5100, greater than 562 and future 570/580/590 codes. `prodDebug` is disabled. `devDebug` and `stagingDebug` have distinct application IDs, non-production demo Firebase configurations, emulator endpoints, and a runtime environment guard. They cannot access production even if the root JSON is accidentally inherited. The prod JSON and signing inputs remain ignored and supplied through the protected build environment.

The staging flavor is an isolated emulator acceptance environment. Promoting it to a remote staging Firebase project requires a separately registered app, API restrictions, App Check provider, protected JSON and an explicit environment-policy change. No production credentials are copied into test flavors.

Crashlytics and Performance Monitoring remain disabled: neither SDK/plugin is added. Existing AppLog redaction and local, scoped ADB evidence are sufficient for this release. Introducing remote diagnostics requires opt-in consent, stripping names/emails/UIDs/tokens/queries/document content, separate Firebase apps per environment, 30-day maximum retention where supported, and an approved access group. This is a completed evaluation, not a claim that monitoring has been enabled.

The GitHub repository is public. R8 mappings and native symbols must not be published as public Actions artifacts. Use a private IAM-controlled evidence prefix/bucket with no download tokens, and record hash, version, git revision, build toolchain, certificate, uploader and timestamp. Production OTA metadata and `ai/stable/apk/` remain separate from private build evidence. Private evidence is retained for at least the lifetime of each supported APK; remove it only after support ends under a recorded retention review.

## Validation

`FirebaseEnvironmentPolicyTest` covers production/debug/project mismatch. Release verification checks the installed package identity, certificate and increasing versionCode. `dev`/`staging` JSON values are synthetic demo configuration, not service credentials. QA uses Firebase emulators and isolated Room fixtures; a passing demo test does not prove production deployment or device biometric acceptance.

## Rollback

Restore source from the pre-change snapshot and build a corrective APK with a higher versionCode. Keep the current Room v12/v2 migration graph and production identity. Restoring OTA metadata only stops future offers; it does not downgrade installed devices. No OTA publication is authorized by this ADR.
