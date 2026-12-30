# JARVIS Repository Audit Report

**Audit date:** 2026-12-30  
**Repository:** `jarvis-wakeword-android`  
**Branch / HEAD:** `main` / `24edb367cff2c213e710d4e8bfa39bc3c73dc96f`  
**Prior baseline:** `REPOSITORY_AUDIT.md` (2026-12-29, revision `02585d6`)  
**Audit mode:** Read-only static source inspection. Only this report file was created.

---

## 1. Scope, method, and verification status

### What was inspected
- All active Kotlin sources under `app/src/main/java/com/jarvis/wakeword/`.
- `app/src/main/AndroidManifest.xml`, `app/build.gradle.kts`, root Gradle files, and `.github/workflows/android.yml`.
- Existing tests under `app/src/test/`.
- Prior audit `REPOSITORY_AUDIT.md` and the untracked backup/script directories without modifying them.

### What was verified
- Git branch is `main` at `24edb367cff2c213e710d4e8bfa39bc3c73dc96f`; tracked files are clean.
- Pre-existing untracked backups, helper scripts, and `AGENTS.md` were left untouched.
- Findings below are confirmed by source inspection with file/line references. They are **not** runtime-tested results.

### What was NOT verified
- **No Gradle build, unit test, lint, instrumentation test, or APK install was run.**
- No Android SDK is configured in this environment (`ANDROID_HOME` and `ANDROID_SDK_ROOT` are unset). Java is OpenJDK 17, matching the CI workflow, but a build toolchain is still required.
- No voice, wake-word, barge-in, TTS, network-provider, or device-behavior verification was performed.
- No physical-device testing (including the previously referenced Poco F7) was performed.

---

## 2. Executive summary

The project is a broad, feature-dense single-module Android app with a working-looking architecture for chat, voice, missions, memory, search, attachments, and device tools. However, static inspection found several high-impact integration defects that can make advertised features fail or behave inconsistently:

1. **Split and contradictory API-key storage.** `KeysActivity` encrypts provider keys via `Vault`, while core Gemini/Tavily paths read plaintext `Brain.prefs`. Keys saved through the new Keys screen are effectively ignored by the main chat/search paths, and keys saved through Setup are stored in plaintext.
2. **Provider routing is short-circuited and can drop attachments.** `Brain.gemini()` returns early if the Gemini key is missing, preventing Groq/OpenRouter-only configurations from working. Its provider-router condition checks `file == null` but ignores non-empty `files`, so multi-file requests can be routed to a non-Gemini provider without their content.
3. **Phone/calendar features are declared in Setup but not in the manifest, and the interactive phone flow has no active caller.** `SetupActivity` requests `CALL_PHONE`, `SEND_SMS`, and `WRITE_CALENDAR`, none of which are declared in `AndroidManifest.xml`. `PhoneControl.answer()` / `PhoneControl.start()` are only referenced from `Commands.kt`, which has no callers in the active source.
4. **Exported launcher activity accepts unvalidated control extras.** `HudActivity` is exported and processes `screen`, `action`, and `ANDROID_SEND` extras from external intents without caller verification.
5. **Unbounded local retention of sensitive content.** `JarvisStorageGuardian` appends low-priority chat/file content to `review.jsonl` indefinitely, queues important content in `SharedPreferences` with no cap, and only surfaces approval prompts when `HudActivity` is visible. `JarvisFileVault` stages every attachment indefinitely; `Brain` also persists the last attachment to `last_file.json`.
6. **FURY is partially integrated, not a complete autonomous-safety layer.** It provides specialist routing/validation and mission approval integration, but its initial route is passed as prompt guidance rather than enforced execution policy; malformed model output handling is brittle; and several mission/phone/share flows have correctness gaps.
7. **Testing is minimal.** The only test source is `FuryCoordinatorTest.kt` (4 structural unit tests). CI now runs tests and builds on push/PR/dispatch, but there are no instrumented, UI, routing, storage, or end-to-end tests.

---

## 3. Architecture verified in active source

| Area | Verified implementation and boundary |
| --- | --- |
| Core chat / Brain | `Brain.kt` routes chat through local features, model providers, search, attachments, agents, and missions. It persists history and last-attachment state. |
| Agent routing | `AgentHub.kt` contains `Agents`, specialist definitions, explicit-address routing, and intent classification. It is not a separate centralized runtime service. |
| Memory | `Memory.kt` uses SQLite (`jarvis.db`) with keyword-based retrieval. `Brain.kt` adds persisted conversation/attachment context and `JarvisStorageGuardian` approval gating. |
| FURY / Missions | `FuryCoordinator.kt` classifies risk, maps legacy agents to specialists, creates plans, and validates them. `Missions.kt` uses FURY output as planning guidance, parses/validates steps, manages dependencies, requires approval in sensitive paths, executes bounded tasks, and reviews results. |
| Safety / device actions | `Sentinel.kt` performs read-only device checks. `AgentCore.kt` / `AgentTools.kt` implement tool boundaries. `PhoneTools.kt` handles a narrow set of immediate phone controls. `PhoneControl.kt` implements a separate confirm-then-act call/SMS/calendar flow, but see wiring/missing-permission defects below. |
| Voice | `WakeWordService.kt` orchestrates foreground listening, wake-word detection, recognition, TTS, and turn-taking. `VoskSpeech.kt`, `CloudSpeech.kt`, `BargeIn.kt`, `SpeakerId.kt`, and `VoiceEnrol.kt` provide related paths. `Guardian.kt` handles service lifecycle checks/receivers. |
| Attachments | `Attach.kt` reads/stages files into `JarvisFileVault`; `Brain.replyFiles` analyzes up to 20 files; `Brain.reply` handles single attachments. |
| Reminders / scheduling | `Reminders.kt` and `Schedule.kt` use `AlarmManager`, broadcast receivers, and notifications. `ReminderReceiver` restores alarms after boot. |
| Search / knowledge / media | `UniversalSearch.kt`, `UniversalSearchFivePhase.kt`, `Feeds.kt`, `Finance*.kt`, `Scouts.kt`, `JarvisRecall.kt`, `JarvisKnowledge.kt`, `JarvisArchive.kt`, `Skills.kt`, `SkillFactory.kt`, `AppBuilder.kt`, `Graph.kt`, `Memory.kt`, and `PlayerActivity.kt` provide feature modules. |
| UI | `HudActivity.kt` is the main exported launcher/chat/tab shell. `SetupActivity`, `KeysActivity`, `MissionsActivity`, `GraphActivity`, `FinanceActivity`, `CallActivity`, and `PlayerActivity` are secondary screens. |
| Storage / backup | `Backup.kt` exports/restores `Brain.prefs` plus optional app files. `JarvisFileVault` stages attachments under `filesDir/jarvis_file_vault`. `JarvisStorageGuardian` maintains `filesDir/jarvis_review_later/review.jsonl` and shared-preference approval queue. |

---

## 4. Confirmed defects and risks

Severity reflects static impact on correctness, security, or user data. No exploit or failure was runtime-confirmed.

### P0 — Critical correctness/privacy defects

#### P0-1. API-key storage is contradictory and breaks core provider configuration
**References:**
- `Providers.kt:18-49` — `Vault` encrypts values with Android Keystore AES/GCM into `SharedPreferences("vault")`.
- `KeysActivity.kt:56-58,129` — all keys, including unnamed Gemini/Tavily fields if present, are saved with `Vault.put`; `SAVE KEYS` calls `Vault.put`.
- `SetupActivity.kt:202-204` — saves `gemini` and `tavily` in plaintext `Brain.prefs`.
- `Brain.kt:747,866,978,1138` — reads `gemini`/`tavily` from plaintext `prefs`.
- `ApiManager.kt:109` — checks plaintext `prefs.getString("gemini", "")` for readiness.
- `AgentTools.kt:34,107` — checks/uses plaintext Gemini key.
- `Startup.kt:48`, `More.kt:186` — read plaintext Gemini key.
- `KeysActivity.kt` does not present dedicated Gemini/Tavily sections (only OpenRouter, Groq, Fish, Cloudflare, Finnhub, Alpha Vantage, webhook, GitHub), so there is no coherent single path for those keys.

**Impact:**
- A user who installs keys through the encrypted Keys screen can still get “Please add your Gemini API key” or stale/blank behavior from Brain, search, and AgentTools because those paths never consult `Vault`.
- Keys entered through Setup remain in plaintext while keys saved through Keys are encrypted, creating an inconsistent security and backup model.
- Provider readiness and failover are unreliable across screens.

**Required fix:** Choose one source of truth (prefer `Vault` for all secrets), migrate existing plaintext values once, update every read/write/readiness/test/status path, and remove plaintext fallback after migration.

#### P0-2. `Brain.gemini()` blocks non-Gemini-only configurations and drops multi-file content on routing
**References:**
- `Brain.kt:970-999` — `gemini()` reads plaintext key and returns `"Please add your Gemini API key in Settings."` if blank, before reaching provider routing.
- `Brain.kt:1093-1106` — routing branch is entered only when `file == null`; it does not check `files.isNotEmpty()`.
- `Brain.kt:406-414` / `Brain.kt:1093` path: multi-file `replyFiles` passes `files`, leaving `file == null`.
- `ApiManager.kt:101-161` — may select Groq/OpenRouter based on availability and prompt complexity; those calls receive only text turns and no uploaded file content.
- `Brain.kt:970-996` — CODER can use OpenRouter before the Gemini-key check, but normal chat cannot.

**Impact:**
- Users with valid Groq/OpenRouter keys but no Gemini key are blocked from normal provider routing.
- Multi-file requests (`replyFiles`, up to 20 files) can be sent to Groq/OpenRouter with only file labels and no extracted/uploaded contents, producing unsupported or hallucinated answers.
- Attachment behavior differs unpredictably based on `ai_provider` and prompt length.

**Required fix:** Move provider routing ahead of Gemini-specific key validation (or make Gemini entry validate only when selected), treat `files.isNotEmpty()` as an attachment-bearing request, and explicitly either (a) upload/convert files for non-Gemini providers or (b) fail with a clear message / force Gemini for file analysis.

#### P0-3. Required phone/calendar permissions are requested but missing from the manifest; interactive PhoneControl flow has no caller
**References:**
- `app/src/main/AndroidManifest.xml:10-41` — declares `READ_CONTACTS` (twice), `READ_CALENDAR`, etc.; does **not** declare `CALL_PHONE`, `SEND_SMS`, or `WRITE_CALENDAR`.
- `SetupActivity.kt:92-98` — requests `CALL_PHONE`, `SEND_SMS`, `READ_CALENDAR`, `WRITE_CALENDAR` at runtime.
- `PhoneControl.kt:231-233` — uses `ACTION_CALL` when `CALL_PHONE` is granted, otherwise `ACTION_DIAL`.
- `PhoneControl.kt:265-270` — sends SMS directly only if `SEND_SMS` granted.
- `PhoneControl.kt:279-300` — writes calendar events/reminders directly only if `WRITE_CALENDAR` and `READ_CALENDAR` granted.
- `Commands.kt:10-17` — is the only caller of `PhoneControl.answer()` / `PhoneControl.start()` and `Schedule.handle()`.
- Repository search shows no active reference to `Commands.handle` from `Brain`, `WakeWordService`, `HudActivity`, or other active classes.

**Impact:**
- Direct call/SMS/calendar-write branches in `PhoneControl` cannot be granted on modern Android because undeclared permissions are denied. The app may repeatedly show a permission as unavailable.
- The intended spoken multi-turn phone flow (`PhoneControl.answer` / `start`) and `Schedule.handle` are not wired into the active conversation entry points; users reach only whichever narrower `PhoneTools`/`Reminders` paths Brain calls directly.
- `READ_CONTACTS` is duplicated in the manifest, which is a hygiene/CI-warning issue and should be cleaned up carefully without changing intended permissions.

**Required fix:** Decide whether direct call/SMS/calendar-write are supported. If yes, declare the permissions and verify Android 13+ `POST_NOTIFICATIONS`, telephony feature availability, and runtime request UX; if not, remove unreachable requests/branches and use intent-based dial/send/insert flows. Then wire the intended handler(s) into a single, tested conversation dispatch path (or remove dead code).

### P1 — High-impact functional/security defects

#### P1-1. Exported `HudActivity` processes untrusted intent extras and attachments
**References:**
- `AndroidManifest.xml:86-118` — `HudActivity` is `exported="true"` with MAIN/LAUNCHER and `ACTION_SEND` filters for `image/*`, `text/*`, `application/pdf`, `application/json`.
- `HudActivity.kt:176-214` — `receive()` reads `screen`, `ACTION_SEND` stream/text, and arbitrary `action` extras; `perform()` can open Settings (`@settings`), start voice service (`@talk`), open missions, trigger folder/file pickers, and attach a `content:` URI from `@doc:` if it starts with the stored folder prefix.
- `HudActivity.kt:188-192` — URI trust check is a string `startsWith("$folder/")` check on a `content` URI, not a persisted-URI permission/grant check.

**Impact:**
- Any installed app can launch JARVIS with control extras to navigate/open sensitive-adjacent screens, trigger microphone service startup prompts/flows, or supply shared content.
- The prefix-based folder check is susceptible to malformed or spoofed URI strings if a provider can issue matching content URIs; it does not prove the app holds a grant for that exact document.
- Shared text/files are automatically attached to a new conversation context. Even if not auto-sent, this is an unexpected state change from external input.

**Required fix:** For exported `HudActivity`, validate `intent.action`, reject unknown control extras from external callers (or require explicit user confirmation / non-exported routed intents via internal PendingIntent), use `Intent.FLAG_GRANT_READ_URI_PERMISSION` + `takePersistableUriPermission` / `contentResolver` permission checks instead of string prefixes, and cap/validate shared payloads and MIME types. Consider splitting launcher/share activity from privileged action handling.

#### P1-2. Unbounded retention of sensitive chat, files, and approval queues
**References:**
- `JarvisStorageGuardian.kt:28-36` — appends every low-priority observed chat to `review.jsonl`.
- `JarvisStorageGuardian.kt:61-75` — appends to `pending_approval` JSON array in `SharedPreferences` with no size/count limit.
- `JarvisStorageGuardian.kt:78-102` — `observeChat` queues every `YOU:` line classed important or writes short/low-priority content to review; `observeFile` queues important filenames/descriptions and appends low-priority files.
- `JarvisStorageGuardian.kt:167-233` — approval only appears via `onAppVisible`, called from `HudActivity.kt:318`; the cancel listener leaves the item queued.
- `JarvisFileVault.kt:15-66` — copies every shared/attached URI into `filesDir/jarvis_file_vault` under a timestamped name; no deletion/retention path exists in this object.
- `Attach.kt:50-124` — calls `JarvisFileVault.stage` for every attachment.
- `Brain.kt:90,118-135,199-203,249-252` — persists `last_file.json`; chat clear deletes `last_file.json` but does not delete staged vault files.
- `JarvisFileVault.kt:43-47` — staged filename uses only `System.currentTimeMillis()` plus sanitized name; same-millisecond collisions can overwrite an in-flight file.

**Impact:**
- `review.jsonl` and `pending_approval` grow without bound, duplicating potentially private conversation/file metadata on disk and in SharedPreferences.
- Files copied into the vault remain on disk after chat clear or mission completion, contrary to user expectations of “clear chat” and privacy minimization.
- Bounded storage pressure warning logic (`warningLevel`) does not solve unbounded content retention.
- Buried approval prompts can be silently deferred forever.

**Required fix:** Add retention limits/quotas and pruning for `review.jsonl` and the approval queue; use a database or bounded queue with atomic updates; provide clear UI/action to delete review items and staged vault files; delete staged copies when attachments are cleared or after a configurable TTL; add cleanup on chat clear; make staging names collision-safe (UUID or nanosecond + atomic create).

#### P1-3. Backup/restore does not cover encrypted keys and has inconsistent secret filtering
**References:**
- `Backup.kt:22` — `secrets = setOf("gemini", "tavily")`.
- `Backup.kt:91-115` — exports only `Brain.prefs` and files returned by `files`; does not include `Vault` (`SharedPreferences("vault")`).
- `Backup.kt:149-152` — restore removes missing prefs keys except listed secrets; Vault is untouched.
- `More.kt:186` — separately reads plaintext `gemini`; other backup-related filtering differs from `Backup.secrets`.

**Impact:**
- “Save a backup” does not preserve encrypted provider keys (OpenRouter, Groq, Fish, Cloudflare, GitHub, etc.), as the message “saves everything JARVIS knows” implies.
- Keys saved via Setup are exported in plaintext JSON (with warning to keep private), while keys saved via Keys are omitted — a confusing and inconsistent security model.
- Restoring a backup can leave a mixture of old and restored provider state.

**Required fix:** Define an explicit backup schema that includes encrypted Vault entries (or intentionally excludes all secrets in both modes and documents that), align secret filtering with the chosen key store, and add a migration path for plaintext keys. Never silently mix plaintext/encrypted sources.

#### P1-4. Reminder persistence, notification timing, and concurrency defects
**References:**
- `Reminders.kt:75,85` — reminder IDs are `(System.currentTimeMillis() % Int.MAX_VALUE).toInt()`, risking collisions for rapid adds or ID reuse.
- `Reminders.kt:130-137` — load/store uses unsynchronized SharedPreferences read-modify-write; concurrent handlers can lose reminders.
- `Reminders.kt:154-155` — `restore()` re-arms every stored alarm, including past-due reminders, which may fire immediately or repeatedly depending on AlarmManager behavior.
- `Reminders.kt:171-179` — `fire()` removes the reminder from storage before building/posting the notification; process death/crash in between loses it with no retry. `fire()` also updates notification channel inside a call path without checking notification permission.
- `Reminders.kt:44-73` — parsing computes `time`/`tomorrow` and can schedule only future times for clock parsing, but relative/short formats and timezone/DST edge cases are not test-covered.
- `Reminders.kt:183-200` — `fire()` uses full-screen intent and notification even if `Notify.allowed`/full-screen intent permission is absent; `CallActivity` handles a permission check separately, but notification behavior across Android 13/14 needs verification.

**Impact:** User reminders can be lost, duplicated, or unexpectedly fire after reboot when overdue; concurrent mission/voice reminder creation can lose updates.

**Required fix:** Use unique monotonic IDs (AtomicLong/UUID or persisted counter), synchronize read-modify-write (or single DB/StateFlow), mark fired only after successful notification scheduling, decide policy for overdue reminders on boot, and request/verify notification and exact-alarm permissions with clear fallbacks.

### P2 — Correctness, reliability, maintainability issues

#### P2-1. FURY/mission JSON parsing is brittle and includes dead fallback code
**References:**
- `Missions.kt:726` — extracts model output with `text.substring(text.indexOf('['), text.lastIndexOf(']') + 1)`. If `[`/`]` are missing, `substring` can throw or include unrelated text; fenced code blocks/extra brackets can break parsing.
- `Missions.kt:884-889` — `specialistProfile` construction ends with `} ?: ""` followed by `?: "Complete the assigned role carefully."`; the second Elvis fallback is unreachable dead code.
- `Missions.kt:103` — mission ID is `System.currentTimeMillis()` (Long), collision risk if two missions are created rapidly; approval key handling should be inspected against persistence/ID reuse.
- `Missions.kt:930` — detects share intent using English verb regex `(send|share|post|publish|email|message)`, so non-English goals or ambiguous goals can change mission completion/share workflow incorrectly.
- `MissionsActivity.kt:396-402` — “APPROVE AND SHARE” launches a generic `ACTION_SEND` chooser rather than a recipient-specific delivery flow; if no handler exists it can fail or leave the mission approved without sharing.
- `Missions.kt:870-879` — mission tool execution for `phone`/`reminder` can only use the narrow `PhoneTools`/`Reminders` handlers, not the interactive `PhoneControl` flow; error messages are thrown as generic exceptions.

**Impact:** Malformed/verbose model output can cause planning failures or fallback to wrong behavior; the unreachable fallback hides a prior logic error; English-only share detection is fragile; approval and execution expectations can diverge from what the UI implies.

**Required fix:** Use a tolerant structured parser (strip code fences, locate balanced JSON arrays, validate schema), remove dead fallback, use collision-safe mission IDs with transactional persistence, replace language-specific share detection with an explicit structured plan field or deterministic action classification, and make mission tool execution call the same permission-aware tool layer as chat.

#### P2-2. Provider readiness and key plumbing inconsistencies beyond P0-1
**References:**
- `SetupActivity.kt:118-119,202-204` — setup reads/writes plaintext keys; no migration to `Vault`.
- `More.kt:186` — reads gemini key directly from prefs for status/settings.
- `Startup.kt:48` — reports Gemini state from plaintext prefs while other providers use `Vault`.
- `ApiManager.kt:109` vs `ApiManager.kt:51` — readiness uses plaintext Gemini but `Vault`-backed providers elsewhere.
- `KeysActivity.kt` — does not expose Gemini/Tavily sections; `save()` loops every non-empty box and calls `Vault.put`, but existing Setup keys are not migrated or cleared.
- `Providers.kt` — `Vault.get` returns `""` on any error (`runCatching...getOrDefault("")`), which silently treats a keystore/decryption failure as “not configured”; no error surfaced to UI/logs.

**Impact:** Provider status can show incorrect readiness; users can re-enter keys endlessly; decryption failures are silently hidden. `Vault` also has no user-authentication requirement on the keystore key, which is acceptable for background voice use but should be a documented trade-off.

**Required fix:** Unify key storage/readiness, add migration and key-status UI, surface decryption errors distinctly from missing keys, and document backup/security semantics.

#### P2-3. Attachment handling and provider limits are inconsistent
**References:**
- `Attach.kt:29-39` — image shrink uses `ImageDecoder` only on API >= 28; minSdk is 26, so API 26–27 path falls through to base64 of original staged file.
- `Attach.kt:62-73` — text preview reads up to 120k chars and returns preview with note; full original is only in vault.
- `Attach.kt:75-106` — only images/PDF <= 4 MB are base64-inlined; larger or other `image/audio/video/pdf` types rely on upload path; other types get a metadata-only “cannot analyse” response.
- `Brain.kt:216-230` — `replyFiles` requires 1..20 files and always calls Gemini path via `gemini(... files = chosen)`; basis for provider routing is covered in P0-2.
- `Brain.kt:1030-1090` — attachment content injection/upload handling depends on `localPath` and exceptions; `throw e; model = fast; ask(model)` structure is hard to audit and should be reviewed with a focused test.
- `Brain.kt:90,199-203,249-252` — last-file persistence and clear behavior as in P1-2.

**Impact:** Some file types silently degrade to metadata-only answers; API 26–27 behavior differs; attachment routing can misrepresent capability. Vault snapshot lifetime can duplicate sensitive data.

**Required fix:** Define a tested attachment capability matrix per provider and file type; surface unsupported types clearly; add retention cleanup; add tests for size/type boundaries; simplify retry/fallback control flow in `gemini`.

#### P2-4. Home-screen widget and external-facing components need permission/reliability review
**References:**
- `AndroidManifest.xml` — `TalkWidget` is non-exported APPWIDGET_UPDATE receiver, but verify widget provider metadata (`res/xml/talk_widget`) and click PendingIntents; `CallActivity` uses full-screen intents and `USE_FULL_SCREEN_INTENT`; Android 14 restricts full-screen intent permission (`CallActivity.kt:26-39` opens settings-based request flow).
- `AndroidManifest.xml:10-41` — duplicate `READ_CONTACTS` at lines 11 and 41.
- `AndroidManifest.xml` — declares broad sensitive permissions (`SYSTEM_ALERT_WINDOW`, `REQUEST_INSTALL_PACKAGES`, `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`, location, camera, contacts, calendar, wake lock). Each needs justified UX and scoped use; verify Play policy/compliance if distribution expands beyond sideloading.
- `WakeWordService.kt:150,171-172,223-229,974-1004` — partial wake lock and foreground service lifecycle; `Guardian.kt:81-107` registers receivers conditionally and unregisters on stop; verify all lifecycle paths (crash/restart/notification permission denial) and `startForeground` failure handling on Android 12+ (ForegroundServiceStartNotAllowedException) exist.

**Impact:** Potential background-start crashes, permission-denial failures, and excess battery/privacy exposure. Manifest hygiene can fail lint/policy checks.

**Required fix:** Run Android lint and targeted API 26/31/33/34/35 tests; make foreground start error-handled (`try/catch` around `startForegroundService`), ensure wake lock is released on every exit path, remove duplicate permission, and ensure full-screen intent falls back to heads-up notification when disallowed.

#### P2-5. SkillFactory / AppBuilder / web content safety needs verification
**References:**
- `SkillFactory.kt:20-25` — claims generated JS runs in a sealed WebView with no network/files/phone access, but implementation details (JS bridge, WebView settings, resource loading, timeouts) require security review; tests absent.
- `AppBuilder.kt:20-24` — model-written HTML is wrapped into an Android project and pushed to the user’s GitHub repository by a token stored in `Vault`; ensure explicit confirmation, scoped token handling, safe archive handling, and no silent push.
- `HudActivity.kt:1180-1190` — external links opened through `Intent.ACTION_VIEW`; verify URL scheme validation (currently `runCatching { startActivity(Intent(ACTION_VIEW, Uri.parse(address))) }` can attempt arbitrary schemes). Similar patterns in `Scouts.kt:115`.
- `UniversalSearchFivePhase.kt:100-130` — Tavily API key is passed as an argument from Brain (plaintext prefs) and cache is in-memory; check cache key includes user/date/provider and bounded size.

**Impact:** Generated/remote content and tokens are high-risk surfaces; no tests or explicit allowlists were found. Not all claims could be proven or disproven statically; treat as audit follow-up, not confirmed exploit.

**Required fix:** Harden WebView (`javaScriptEnabled` only for sandboxed generated page, no `addJavascriptInterface` with powerful bridge, disable file/network access unless explicitly needed, enforce timeouts and CSP), validate outbound URL schemes (`http`/`https` only), bound caches/queues, and add unit/instrumentation tests for generated code isolation.

#### P2-6. Dead or duplicate code and maintainability issues
**References:**
- `Commands.kt` has no caller in active source (see P0-3).
- `Startup.kt`, `More.kt`, `SetupActivity.kt`, `Brain.kt`, `ApiManager.kt`, `AgentTools.kt`, `Backup.kt` all independently define or filter key state.
- `app/src/test/java/com/jarvis/wakeword/FuryCoordinatorTest.kt` has only 4 tests (lines 10-38): sensitive plan requires approval, rejects tampered approval, rejects unknown specialist, rejects empty goal.
- Source tree contains untracked backup files/scripts and a tracked backup-like `h origin HEAD` artifact (`h origin HEAD` visible in repo root listing); multiple `*_backup` directories and Python scripts obscure active source. They must be preserved unless the user explicitly approves cleanup.
- No README/developer setup guide tracked.

**Impact:** Harder onboarding, higher regression risk, and unclear authoritative code paths.

**Required fix:** After ownership verification, archive/remove backup artifacts in a separate approved change; add a concise README with build/test/setup/security design; delete dead code or wire it intentionally; keep backups out of source directories.

---

## 5. FURY assessment

### What FURY actually does
`FuryCoordinator.kt`:
- Defines specialist registry (`FRIDAY`, `XAVIER`, `ROCKET`, `ULTRON`, `FURY`, `VISION`, `STRANGE`) with instructions/boundaries/quality checks.
- `classifyRisk(goal)` (lines 164+) returns `ROUTINE` or `SENSITIVE` based on keyword/heuristic classification.
- `createPlan(goal)` (lines 177+) builds a `FuryMissionPlan` with per-step risk and `requiresApproval`.
- `validate(plan)` (lines 236+) checks non-empty goal, known specialists, expected risk flags, approval consistency, and bounded step structure.
- `Missions.kt` calls `FuryCoordinator.createPlan` as prompt guidance, validates it (`Missions.kt:706-708`), and then asks the model for a JSON array of steps. Mission approval is tied to `FuryRisk.SENSITIVE` via `requiresApproval` (`Missions.kt:731+`, `Missions.kt:955-957`).

### Verdict
**FURY is a well-structured routing/validation foundation, not a complete autonomous execution security boundary.** It meaningfully improves role selection and enforces structural checks at plan-creation time, and its four unit tests cover key validation invariants. However:
1. **Planning is model-driven and advisory.** The model is asked to follow FURY route guidance, but the generated JSON steps are only checked for role/tool/dependency shape — not proven equivalent to FURY’s route or risk classification. A goal classified `ROUTINE` can still produce steps with high-impact tools if validators allow the tool; risk propagation relies on goal-level classification, not per-step action analysis. Conversely “sensitive” can over-approve routine steps.
2. **Brittle parsing and dead fallback** (P2-1) undermine reliability of planning/review.
3. **Tool execution boundary is split across `Missions`, `PhoneTools`, `Reminders`, `AgentTools`, and `Brain`.** Approval exists for mission share and some AgentTools, but device-action permission/approval consistency depends on the individual tool path; `PhoneControl` is not wired into mission/voice dispatch.
4. **Share semantics are approximate.** English regex detection and generic chooser share (P2-1) do not prove the intended recipient/target or guarantee user-visible delivery.
5. **No tests cover mission parsing, dependency execution, approval tickets, tool rejection, or failure/timeout recovery** beyond coordinator validation.

### Recommended FURY next steps
- Turn FURY route into an enforced policy: derive allowed tools/risk from the validated plan and reject generated steps that exceed the approved route/risk unless the user explicitly re-approves.
- Replace goal-keyword risk classification with per-step capability-based classification (e.g., send/call/write/install/publish/spend/network-upload) plus detachable user approval UI.
- Add property/fuzz tests for malformed/evil model output and instrumented tests for approval ticket lifecycle.
- Route all device/sharing tools through one audited executor with centralized approval, logging, and permission checks.

---

## 6. Security and privacy summary

### Credentials and secrets
- Contradictory plaintext vs Keystore-backed storage (P0-1, P1-3).
- `Vault` encryption is mechanism-sound in principle (AES/GCM Android Keystore) but `get` swallows all exceptions as empty string, hiding failures; key is not user-auth-bound (document trade-off).
- Export of plaintext Gemini/Tavily keys in backup JSON is explicitly warned but still high risk if backups are synced/shared.

### Exported components / intent handling
- `HudActivity` exported with custom `screen`/`action` extras and `ACTION_SEND` filters; trust assumptions not enforced (P1-1).
- `CallActivity`, `PlayerActivity`, `MissionsActivity`, `GraphActivity`, `KeysActivity`, `FinanceActivity` are non-exported. Receivers/workers should be rechecked after fixes for exported defaults (Android 12+ requires explicit `android:exported`; current manifest has explicit values for listed components, verify all remaining components).

### Sensitive permissions
- Broad permissions: microphone, camera, location, contacts, calendar, overlay, install packages, battery-optimization exemption, notifications, exact/full-screen alarms, wake lock.
- Undeclared requested permissions for call/SMS/calendar-write (P0-3).
- Phone/SMS/calendar access requires careful UX and policy justification; if the app is not a default dialer/SMS app, prefer system intents over direct privileged operations.

### Local data retention
- Unbounded `review.jsonl`, approval queue, file vault, `last_file.json`, chat log, and memories; no automatic cleanup found for vault/review (P1-2).
- `android:allowBackup="false"` is set in manifest (good), but local app files still accumulate.

### Network and remote content
- Provider endpoints use HTTPS in inspected paths (`Providers`, `Brain`, `ApiManager`, `UniversalSearchFivePhase`, `Finance`, `Scouts`). No hardcoded API keys were found in the inspected Kotlin source.
- Generated skills/app-building and external-link opening need explicit sandboxing/scheme validation review (P2-5).
- Sessions/logs should avoid logging keys; ensure exception messages from HTTP providers do not echo request headers/keys (read current `Providers.request` error body only; verify other paths).

### WebView / content
- Only `PlayerActivity` and `SkillFactory` references found; verify WebView settings, JS bridges, and URL loading restrictions in a dedicated security review.

---

## 7. Testing and CI gaps

### Current state (verified)
- Unit tests present: only `app/src/test/java/com/jarvis/wakeword/FuryCoordinatorTest.kt` (4 tests; JUnit 4).
- `.github/workflows/android.yml`:
  - Triggers on `push` to `main`, `pull_request` to `main`, and `workflow_dispatch`.
  - Uses Ubuntu, JDK 17, Android SDK 35 (`platforms;android-35`, `build-tools;35.0.0`).
  - Runs `./gradlew :app:testDebugUnitTest`, then `./gradlew :app:assembleDebug`, uploads debug APK artifact (14-day retention).
  - Uses optional `DEBUG_KEYSTORE` secret with Gradle default debug key fallback for forks.
- Per this audit’s read-only constraint, **none of these commands were executed in this environment**; `ANDROID_HOME` is unset, so the build could not have been reproduced locally without setup.

### High-value missing tests
1. **Key storage/migration:** save via Setup vs Keys; decrypt failure behavior; readiness checks; backup/restore with/without keys.
2. **Provider routing:** Gemini-only, Groq-only, OpenRouter-only, all, none; explicit provider selection; failover; empty response; exception messages; multi-file with non-Gemini.
3. **Attachment matrix:** API 26/28+, text/image/PDF/audio/video/other, >4 MB, 1/20/21 files, vault cleanup, missing URI permission, partial read errors.
4. **FURY/Missions:** malformed/fenced/extra-bracket JSON, unknown tools/agents, invalid dependency graphs, max steps/timeouts, approval ticket tamper/expiry, stop/cancel mid-execution, review fail/revise/pass, sharing outcomes.
5. **Reminders/Schedule:** parsing (relative/clock/tomorrow/DST), collision IDs, concurrent add/remove, boot restore overdue, notification permission denial, exact alarm fallback.
6. **Security/intent:** external `HudActivity` intents with `screen`/`action`/`ACTION_SEND`/`@doc:`, bad URIs/MIME, oversized payloads, exported component audit.
7. **StorageGuardian:** classification edges, queue caps, concurrent observeChat/observeFile, approval cancel/later/review, cleanup.
8. **Voice/service lifecycle:** wake-word state machine, TTS fallback, offline/online transitions, barge-in opt-in, speaker ID gating, foreground notification/start failures, wake lock release.
9. **Device/API-level tests:** at least compile/lint instrumentation smoke tests on API 26, 31, 33, 34, 35; permission and full-screen intent behavior.
10. **Static checks:** Android lint, Kotlin compiler warnings, dependency/secret scan. Add `./gradlew lintDebug` to CI after fixing current warnings.

---

## 8. Build and device status / limitations

- **Build status:** Not executed in this audit. Repository has a GitHub Actions workflow that appears structurally capable of building with JDK 17/SDK 35, but current checkout's build/test result is unverified.
- **Test status:** Not executed. Only static existence of 4 JUnit tests verified. Do not claim FURY tests pass until CI/local run confirms.
- **Device status:** Not installed or tested on any physical device; wake-word accuracy, battery impact, barge-in, Vosk model download/offline behavior, screen-off operation, accessibility/overlay permissions, notification/full-screen intent behavior, and actual provider calls remain unverified.
- **Environment limitations:** No Android SDK installed/configured (`ANDROID_HOME`/`ANDROID_SDK_ROOT` unset); operations were limited to read-only source/static checks by audit requirement.
- **Preserved user assets:** Untracked backup directories (`.api-dashboard-backup-20261228-101311/`, `.fish-audio-backup-20261228-094418/`, `.knowledge-brain-backup-20261228-121018/`, `.memory-intelligence-backup-20261228-114048/`, `.smart-routing-backup-20261228-102924/`, and other root backup/script files) were not modified or deleted.

---

## 9. Prioritized comprehensive repair plan

### Phase 0 — Baseline safety net (do first)
1. Set up/verify JDK 17 + Android SDK 35 build locally or in a disposable CI branch; record exact commands/results.
2. Run existing `:app:testDebugUnitTest`, `lintDebug`, and `assembleDebug`; capture baseline warnings/failures.
3. Add CI jobs for lint and (once stable) instrumented smoke tests; ensure fork-safe secret handling remains.
4. Create a migration/compatibility test harness for preferences and backup files before changing key storage.

### Phase 1 — Fix P0 correctness and security blockers
1. **Unify secret storage** (P0-1/P2-2): migrate `gemini`/`tavily` from `Brain.prefs` into `Vault`, delete plaintext after successful migration, standardize reads/writes/readiness across `Brain`, `ApiManager`, `AgentTools`, `SetupActivity`, `KeysActivity`, `More`, `Startup`, `Backup`. Add tests for both legacy upgrade and fresh install.
2. **Fix provider routing/attachments** (P0-2/P2-3): allow non-Gemini-only setups; gate Gemini-specific validation only when Gemini selected; treat `files.isNotEmpty()` as attachment-bearing; define and test provider capability for file analysis or explicitly fail over only with clear user-visible explanation.
3. **Resolve PhoneControl permissions/wiring** (P0-3): add/remove manifest permissions intentionally; remove duplicate `READ_CONTACTS`; wire or retire `Commands`/`PhoneControl`; test dial/SMS/calendar flows on API 26–35.
4. **Harden exported `HudActivity`** (P1-1): restrict external extras, validate schemes/URIs and MIME/size, require user confirmation for sensitive actions triggered externally, use grant-based URI access.
5. **Bound retention and add cleanup** (P1-2): cap/trim review queue and `review.jsonl`; TTL/delete `jarvis_file_vault`; atomic/collision-safe staging names; cleanup on chat clear and mission/attachment completion; expose delete controls.
6. **Fix backup schema** (P1-3): include or explicitly exclude all secrets consistently; migrate plaintext keys; test restore on dirty/old state.

### Phase 2 — Reliability and mission hardening
1. Fix Reminders IDs/concurrency/fire ordering/boot overdue policy and permission fallbacks (P1-4); add unit tests with injectable clock/prefs/alarm scheduler.
2. Harden Missions/FURY parsing, dead fallback, ID collisions, share detection/target semantics, and centralized permission-aware tool execution (P2-1, Section 5).
3. Harden `WakeWordService`/`Guardian` foreground start, wake lock release, notification permission handling, and receiver lifecycle (P2-4).
4. Audit and harden `SkillFactory` sandbox, `AppBuilder` push/archive flows, external `ACTION_VIEW` URL scheme handling, and WebView settings (P2-5).
5. Add bounded caches/queues for Universal Search and storage guardian; ensure sensitive content is not echoed in logs/errors.

### Phase 3 — Verification on device
1. Install debug APK on target physical device(s); verify permissions prompt paths, wake word, continuous conversation, barge-in opt-in, Vosk offline download/fallback, cloud voice fallback, notifications/full-screen reminders, attachments (text/image/PDF/large/unsupported), search online/offline, missions approval/cancel/share, backup/restore.
2. Measure battery/wake-lock behavior and storage growth over a multi-day test; confirm cleanup works.
3. Add regression tests for every defect fixed; wire lint/tests into PR gate.

### Phase 4 — Maintenance
1. After explicit user approval, archive/remove tracked/untracked backup artifacts and helper scripts from active source tree while preserving copies requested by user.
2. Add README covering setup, build, tests, privacy/security model, backup format, key storage, and supported device behavior.

---

## 10. Recommended next engineering task

**Immediate highest-value task:** implement Phase 1 item 1 (unify API-key storage and migrate `gemini`/`tavily` into `Vault`) together with a minimal dependency-injectable key-store migration test. It is self-contained, fixes a confirmed cross-cutting break affecting chat, search, readiness, setup, and backup, and unblocks meaningful testing of provider routing in item 2.

---

## 11. Files inspected (primary)

- Build/CI/config: `app/build.gradle.kts`, `.github/workflows/android.yml`, `app/src/main/AndroidManifest.xml`, `REPOSITORY_AUDIT.md`.
- Core: `Brain.kt`, `ApiManager.kt`, `Providers.kt`, `AgentCore.kt`, `AgentHub.kt`, `AgentTools.kt`, `Memory.kt`, `JarvisRecall.kt`, `JarvisKnowledge.kt`, `JarvisArchive.kt`, `ConversationMemory.kt`.
- Missions/FURY: `FuryCoordinator.kt`, `Missions.kt`, `MissionsActivity.kt`, `Autopilot.kt`, `Team.kt`, `Skills.kt`, `SkillFactory.kt`, `Tools.kt`, `AppBuilder.kt`.
- Device/commands: `PhoneControl.kt`, `PhoneTools.kt`, `Commands.kt`, `Extras.kt`, `Daily.kt`, `Reminders.kt`, `Schedule.kt`, `Sentinel.kt`, `Guardian.kt`, `CallActivity.kt`, `Notify.kt`.
- Voice: `WakeWordService.kt`, `JarvisWakeWord.kt`, `BargeIn.kt`, `CloudSpeech.kt`, `VoskSpeech.kt`, `SpeakerId.kt`, `VoiceEnrol.kt`, `KokoroTtsEngine.kt`.
- Attachments/storage: `Attach.kt`, `JarvisFileVault.kt`, `JarvisStorageGuardian.kt`, `Backup.kt`.
- Search/knowledge/media: `UniversalSearch.kt`, `UniversalSearchFivePhase.kt`, `Scouts.kt`, `Feeds.kt`, `Finance.kt`, `FinanceIntel.kt`, `Graph.kt`, `PlayerActivity.kt`, `Memory.kt`.
- UI/config: `HudActivity.kt`, `SetupActivity.kt`, `KeysActivity.kt`, `More.kt`, `Startup.kt`, `Team.kt`, `Dialogs.kt`, `TalkWidget.kt`.
- Tests: `app/src/test/java/com/jarvis/wakeword/FuryCoordinatorTest.kt`.

*End of report.*
