# J.A.R.V.I.S. Repository Audit

**Audit date:** 2026-12-29
**Audited revision:** `02585d6` on `main`

## Baseline

- The working tree was clean at the audited revision.
- GitHub Actions run [52545779374](https://github.com/ghost-95/jarvis-wakeword-android/actions/runs/52545779374) built and uploaded the debug APK successfully from `main`.
- The workflow uses JDK 17 and Android SDK 35. A local build could not be established in this environment: it has Java 27 and no configured Android SDK (`ANDROID_HOME` is unset). This is an environment mismatch, not evidence that the checked-in revision fails to build.
- No repository test sources or `test`/`androidTest` source sets were found. The workflow currently builds the APK but runs no automated tests.
- There is no tracked README or developer setup guide. The repository includes 26 backup files under the Kotlin source tree and 18 top-level Python scripts, which makes the active source and supported workflow harder to distinguish.

## Architecture verified in active source

| Area | Evidence and current boundary |
| --- | --- |
| Core Brain | `Brain.kt` routes chat, invokes app features and model-backed responses, and persists the chat. |
| Agent routing | `AgentHub.kt` defines `Agents`, specialist prompts, explicit-address routing, and intent classification. It is not a separate `AgentHub` runtime class. |
| Memory | `Memory.kt` stores user memories in SQLite and retrieves by shared words. `Brain.kt` also persists chat and short-lived attachment context. |
| FURY and mission execution | `FuryCoordinator.kt` proposes and validates specialist plans. `Missions.kt` uses the route as planning guidance, validates generated steps, manages dependencies, asks for approval, and executes bounded tasks. The coordinator itself does not execute tools. |
| Safety and device actions | `Sentinel.kt` handles device-security checks; `Missions.kt` requires approval before mission execution and validates an approval ticket; supported phone actions are routed through `PhoneTools.kt`. These are distributed controls, not one centralized safety engine. |
| Voice | `WakeWordService.kt` coordinates wake-word, recognition, response speech, and turn-taking. `VoskSpeech.kt` provides offline recognition with model download on first use; cloud and Android recognition paths are also present. `BargeIn.kt` is optional and starts only when `talk_over_v2` is enabled. |
| Existing app features | Active modules/call paths exist for attachments (`Attach.kt`), reminders (`Reminders.kt`), and staged Universal Search (`UniversalSearch.kt`, `UniversalSearchFivePhase.kt`). Their presence is not proof of on-device correctness. |
| Chat display | `HudActivity.kt` renders chat bubbles without an explicit line cap. Actual clipping and layout on the Poco F7 remain unverified. |

## Gaps and risks to address

1. **No automated behavioral tests.** The current green CI run proves APK compilation and artifact upload only; it does not exercise voice, routing, approvals, reminders, attachments, or search.
2. **No pull-request build gate.** `.github/workflows/android.yml` triggers on pushes to `main` and manual dispatch, not `pull_request`; regressions can reach `main` before the build runs.
3. **Device-specific voice behavior is unverified.** Continuous conversation, real barge-in, recognition quality, wake-word reliability, and screen-off operation require runtime testing. Barge-in is explicitly experimental and opt-in.
4. **No Poco F7 validation.** The successful CI artifact has not been installed or exercised on the target device as part of this audit.
5. **Maintenance friction.** Backup files mixed into the source tree, build/fix scripts, and missing setup documentation obscure which files and commands are authoritative.

## Recommended next steps

### Phase 1 — Close the audit

- Establish a repeatable JDK 17 / Android SDK 35 local build, or clearly designate CI as the canonical build environment.
- Add pull-request CI that can build without depending on repository secrets unavailable to forked PRs.
- Add focused tests for mission planning/approval, voice state transitions, and high-value routing once test seams are available.
- Install the CI APK on the Poco F7 and record results for wake word, continuous turns, barge-in enabled/disabled, Vosk fallback, TTS, attachments, reminders, Universal Search, and chat layout.
- Document the canonical build and APK retrieval steps; classify the backup files before any cleanup.

### Subsequent phases

1. Core Brain and multi-agent orchestration
2. Long-term memory and Personal Knowledge Brain
3. Autonomous workflows and FURY mission engine
4. Voice intelligence and uninterrupted conversation
5. Offline intelligence
6. Real-world visual intelligence
7. Coding, learning, research, and document generation
8. Finance, sports, commodities, and travel intelligence
9. Smart environment and cross-app automation
10. Security, testing, optimization, and final integration

Do not remove backup/source files or replace existing flows until their ownership and runtime use have been verified.

## Follow-up changes in this checkout

- The Actions workflow now runs for pull requests targeting `main`, uses the repository debug key when available, and falls back to Gradle's default debug key when secrets are unavailable.
- A focused JVM test suite now covers FURY sensitive-plan approval requirements, rejects tampered approval state and unknown specialists, and rejects empty goals.
- These tests could not be run in the current environment because it has Java 27 and no Android SDK configured. The first CI run on this change must confirm the new test task and fork-safe build path.
