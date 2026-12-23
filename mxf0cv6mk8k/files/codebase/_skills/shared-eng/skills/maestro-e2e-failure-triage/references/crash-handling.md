# Crash handling

App crashes are grouped by root cause: one Linear ticket per crash signature, listing every affected
flow. Crashes on `main` also alert the platform on-call.

## Crash evidence

Check every failed flow during [funnel step 5](funnel.md#5-logs-around-the-failed-step), not only
flows whose cloud error says `App Crashed`.

|                         | **Android**                                                                                                                             | **iOS**                                                                                                                                                        |
| ----------------------- | --------------------------------------------------------------------------------------------------------------------------------------- | -------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| Crash log               | `FATAL EXCEPTION` / `AndroidRuntime` block for this app's package in `logs/device-logcat.txt` (plus `logs/crash-report.txt` if present) | `logs/crash-report.txt` (exception type, signal, termination reason, symbolicated frames), or `Terminating app due to uncaught exception` in the simulator log |
| In-app stack frames     | packages starting `com.faire.`                                                                                                          | frames from the app's own binary (not `libswift*`, `UIKitCore`, `SwiftUI`, `Foundation`, `CoreFoundation`, `libdispatch`, `libsystem_*`)                       |
| Crashed-app hierarchy   | Android launcher instead of the app                                                                                                     | SpringBoard (home screen icons / dock) instead of the app                                                                                                      |
| Supporting cloud signal | cloud error `App Crashed` / `failure_reason: APP_ERROR`                                                                                 | same                                                                                                                                                           |

Record for each crashed flow: exception type / signal, message or termination reason, the faulting
thread's top ~15 frames, the timestamp, and the screen the flow was on before the crash.

## System kills are not app crashes

The OS or another process ended the app. Examples:

- Android: process killed after Google Play services restarts (the Retailer signup WebView holds a
  Play services font), the low-memory killer, `Force stopping`.
- iOS: watchdog or jetsam termination with no app frames in the crash.

Record a system kill on that flow's single-flow ticket. It is not a crash group and never triggers a
crash alert.

## Crash grouping

Run after every failed flow has finished funnel steps 1–7.

A flow is an **app crash** when its crash log shows a crash of this app's process, or the cloud
error is `App Crashed` / `APP_ERROR` and no system kill explains it.

**Crash signature** = exception type + top in-app frame, written `<ExceptionType> in <Frame>`:

- **Android:** exception class short name (`IllegalStateException`) + first frame in a `com.faire.`
  package, as `Class.method` (no line number, no lambda suffix such as `$lambda$1` / `$1`). For a
  wrapped exception, use the root `Caused by:` exception and its first `com.faire.` frame.
- **iOS:** exception type and signal (`EXC_BAD_ACCESS (SIGSEGV)`), or the uncaught `NSException`
  name, + first frame from the app's own binary that names a Faire type or function, as
  `Type.method()`. Skip compiler-generated frames (`outlined copy/destroy of …`, `thunk for …`,
  `partial apply for …`, `merged …`); for `closure #N in X.method()` use `X.method()`; strip
  `specialized` / `generic` prefixes.
- Never include line numbers, addresses, offsets, thread numbers, hex ids, or object ids.
- No in-app frame on the faulting thread: use exception type + normalized message (ids, numbers,
  and addresses removed).
- No crash log at all (cloud says `App Crashed` but the archive has no crash block or report): the
  signature is `App crash (no crash log)`. Each such flow is its own crash group. Write
  `unconfirmed: crash signature`.

Examples:

- iOS `crash-report.txt`: `EXC_BAD_ACCESS (SIGSEGV)`; frames
  `outlined destroy of (AssociatedAccountType?, AssociatedAccountType?)` →
  `MessengerBadgeNumberRepositoryImpl.refresh()` →
  `closure #1 in closure #2 in MessengerBadgeNumberRepositoryImpl.subscribe()`. Signature:
  `EXC_BAD_ACCESS (SIGSEGV) in MessengerBadgeNumberRepositoryImpl.refresh()`.
- Android logcat: `java.lang.IllegalStateException: Cart item 8f3a2c not found` at
  `com.faire.retailer.cart.CartViewModel.applyPromo(CartViewModel.kt:214)`. Signature:
  `IllegalStateException in CartViewModel.applyPromo`.

Rules:

- Flows with identical signatures form one **crash group**. Different signatures are different
  groups, even when the same set of flows failed.
- Never merge a crash flow with a non-crash flow.
- Each crash group is **Client regression**, Urgent (1).
- Crash groups are mobile-owned: never apply the mWeb tag or Frontend owner line to a crash group,
  even if the crash happened on a WebView screen (note the screen in Identity).

The crash group's ticket format is in [Linear ticket](linear-ticket.md); funnel step 8 runs once for
the group.

## Crash alert (`main` only)

Send only when **Branch** is exactly `main` and crash grouping found at least one crash group.

- Other protected branches (`release_X.Y.Z`, `versionX.Y.Z`, `brandVersionX.Y.Z`) get grouped crash
  tickets but no alert. Feature branches never get one.
- Send even when the crash ticket was reused.
- Post **one** message per upload, after every crash ticket is created or reused.

Use `slack_send_message` as a new top-level post (no `thread_ts`):

| Platform | Channel       | On-call mention          |
| -------- | ------------- | ------------------------ |
| Android  | `C026WNYBX8U` | `<!subteam^S0BBUADGKRN>` |
| iOS      | `CMS4H3QNP`   | `<!subteam^S0BAWKTM5J9>` |

Shape, one `•` line per crash group:

```text
<on-call mention> App crash in <Retailer|Brand> <Android|iOS> E2E on main
Upload: <maestro upload url>
• <crash signature>: <n> flows (<flow names>). Ticket: <linear url>
```

No RCA and no stack trace in the alert.

If the alert post fails, Slack-and-stop: reply in the original Maestro thread with the tool and the
error, then stop.
