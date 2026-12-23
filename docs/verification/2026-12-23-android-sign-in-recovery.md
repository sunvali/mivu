# Android: sign-in recovery

The flaws iOS fixed in #217, checked one by one on Android.

## Source and environment
- **Source:** `c7509db2d328c4c4a5c20a4bab2b7e2ec949a15d` (base `1f50cd10`). The commit after it adds only this record and the parity row.
- **Emulator:** AVD `Mivu_LaneD`, Android 17, API 37, arm64-v8a. Gradle with Android Studio's JBR.
- **Data:** synthetic accounts, tokens and keys only.

## What was wrong and is fixed
- **Signing keys.** Keys were kept before they had verified anything, so a hotel Wi-Fi page in their place broke sign-in until a restart. They are now kept only once they verify a token, and fetched once more when they do not.
- **Expired session.** After ChatGPT refused the saved session, Mivu still tied the next sign-in to the old account. The expired account is now forgotten, so any account can sign in.
- **Disconnect.** It left the account's registration file on the phone. It now goes with the tokens.
- **Sign-in return.** The local listener accepted any `Host` and a slow client could hold it open. It now needs its own address and gives a request 5 seconds in all.

## Already right on Android
Sign-in survives leaving the app, replies are not cached or redirected, and one damaged record does not hide the others.

## Profiles
The connection belongs to the app, not to a profile. Switching, signing out of or deleting a profile leaves it alone; deleting the last one disconnects. After an expired session there is nothing left to disconnect, so that deletion skips it.

## Checks
- **Unit:** `AuthSessionTest` 21/21, `ChatGPTConnectionTest` 41/41, `LoopbackCallbackTest` 7/7, `IdTokenValidatorTest` 8/8, `CoachProviderTest` 14/14. The new tests failed before the fix.
- **Instrumented:** `CredentialStoreTest` 7/7, `SignInReturnTest` 1/1. They ran on the same change before the rebase onto #235, which touches none of these files.

## Reviews
- **QA:** pass, by reading the code. One finding is left as is: if the person cancels a Coach message just as its session expires, the old account stays selected. Any account can still sign in, but a phone with Gemini Nano keeps asking for ChatGPT instead of moving to on-device. Clearing it at launch would break the rule that a saved account never switches provider by itself (`savedAccountStaysChatGPTWhenRestoreIsSkippedOrFails`).
- **UX:** not needed, no screen changed.
- **Ponytail review:** nothing left to fix.

## Not covered
- **Blocked, owner:** a real sign-in, and an expired real session, on a physical phone.
