# ADR 0005 — Session and privacy policy for v5.5.0

## Status

Accepted for v5.5.0.

## Decisions

- `StartupActivity` is exported for the launcher and ignores access-granting intent extras. Online startup always reloads the profile and checks device binding. Login can open Main directly only after its successful profile/device validation. A new process must authenticate again.
- Offline biometric access remains valid for less than 24 hours after the last server validation during the same device boot. It uses monotonic elapsed time and Android's boot count, so a reboot or unavailable boot count requires online validation. The credential payload is encrypted with AES-GCM using an Android Keystore key that requires strong biometric authentication and is invalidated after biometric enrollment changes.
- `MainActivity` listens to the authenticated user document. A UID or status mismatch ends the session, while role changes update the cached profile and immediately remove privileged navigation and content.
- `FLAG_SECURE` is enabled for Login, Main, and the PDF viewer. Checklists run inside Main and inherit the flag. This reduces screenshots and screen recording of credentials, inspection data, and manuals. It may affect support capture workflows.
- Room encryption is deferred to the v5.6 persistence and account-isolation work. Introducing SQLCipher here would change migrations and recovery policy before the owner/account model is complete. The local biometric credential store remains separately encrypted.
- App Check uses the Play Integrity provider configured for APK distribution outside Google Play. Firebase's required recognition settings must not require `PLAY_RECOGNIZED` or `LICENSED`, and must be validated against signed APK installations through every OTA channel before Functions enforcement. This choice requires Google Cloud/Firebase Console setup and an API project link, not Play Store publication.
- Functions temporarily accepts static device proofs only for accounts without `deviceChallengeVersion=550`. The first successful nonce proof records version 550 in the same transaction, and the transaction rejects any concurrent or later static proof. Deploy the compatible Functions code before publishing the APK, then retain legacy proofs until each account completes its first v5.5 device verification.

## Consequences

The app fails closed after process death or an external launcher intent. A user may need to authenticate again after a process restart or after the 24-hour offline window. Firebase Console API-key restrictions and App Check remain release gates that require channel-specific cloud evidence.
