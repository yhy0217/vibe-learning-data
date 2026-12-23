# Mobile settings compatibility and lifecycle

Load this reference from **any repository** (including `Faire/backend` when
editing a server setting) whenever a setting is serialized to or consumed by iOS
or Android clients. The most direct check is `serializeToClients` (or
`exposeToPages`): load this reference whenever it includes any mobile target
(`RETAILER_ANDROID`, `RETAILER_ANDROID_STARTUP`, `RETAILER_IOS`,
`BRAND_ANDROID`, `BRAND_IOS`), when editing mobile readers in `Faire/android` or
`Faire/ios`, or when touching `/api/setting/client` payloads or removing a
client-exposed setting whose mobile serialization has not been ruled out.
Trigger on actual or potential mobile consumption — not on whether the current
checkout is a mobile repo. Skip this reference when `serializeToClients` is
empty or web/internal-only and there is no mobile signal.

Platform-specific implementation mechanics (file locations, Swift/Kotlin APIs,
RxJava/SwiftUI patterns, build/test commands, and repo exceptions) stay in
`faire-settings-backend`, `faire-settings-android`, and `faire-settings-ios`;
see [platform skills](platform-skills.md).

## 1. Detect mobile clients

- Do not assume a single-repo search proves no mobile consumer exists.
- On the backend, inspect client exposure metadata (`serializeToClients`,
  `valueVisibility`, `/api/setting/client` payloads, mobile-shared setting
  collections) and check Settings MCP (`find_setting_usages`,
  `query_setting_metadata`) or cross-repo searches in `Faire/ios` and
  `Faire/android` when reachable.
- Remember that a mobile declaration is usually a **consumer** of a
  backend-defined setting, not an independent audience definition (though
  client-defined-first or purely local debug flags exist — check before
  assuming).

## 2. Supported and shipped app versions

- Merging a mobile PR does not update devices already in the field. Shipped iOS
  (App Store) and Android (Play Store) versions keep reading the setting until
  those versions fall below the minimum supported app version.
- Never remove a backend setting or drop mobile clients from
  `serializeToClients` in the same cycle as removing mobile code reads while
  supported shipped app versions still read it — unless every supported build's
  compiled client default already equals the permanent production value.
- App-version and cohort gating for settings is evaluated server-side; do not
  rely on client OS-version checks or app-registration support flags as
  per-setting app-version gates.

## 3. Defaults, missing keys, and refresh latency

- **Silent fallback on missing keys:** Removing a backend setting or stopping
  mobile serialization does **not** cause a compile error or crash on shipped
  mobile builds — clients silently fall back to their compiled local default.
  If that default is `false`/old behavior for a launched feature, deleting the
  server setting silently reverts the feature for older app versions.
- **Client-defined-first:** A mobile read shipped before the backend serializes
  the key also observes the client's local default until the backend serves a
  value.
- **Asynchronous refresh:** Mobile clients observe flips on a subsequent
  settings fetch / session sync (and some surfaces snapshot once per session),
  not instantaneously. Expect mixed-version and stale-cache windows during both
  rollout and rollback.

## 4. Serialization and schema compatibility

- Keep setting key names, value types, and serialized payload shapes compatible
  across all supported mobile versions. Renaming a key or changing its value
  type breaks compatibility — stage a new setting instead of mutating in place.
- **Enums and protos:** Adding a new server-side enum constant or incompatible
  proto shape before supported mobile builds know about it causes older clients
  to miss the value or fall back to defaults/unknown values. Coordinate new enum
  or proto values with the oldest supported app version (or stage a new
  setting).
- **Visibility:** Restricting `valueVisibility` away from `PUBLIC` can prevent
  mobile client serialization; verify `serializeToClients` rules before changing
  visibility.

## 5. Rollout and rollback sequencing

- **Rollout:** Ship compatible client handling (or confirm safe client default)
  before serving values that depend on new client behavior. Deploy new
  enum/proto definitions to supported builds before referencing them in live
  FSL.
- **Cleanup / removal order (rollback-safe):**
  1. Remove mobile read call sites and client setting declarations.
  2. Wait until supported shipped iOS and Android builds no longer read the
     setting (or verify every supported build's local default matches the
     permanent production value).
  3. Remove mobile `serializeToClients` in a rollback-safe follow-up PR (never
     in the same deploy as consumer or server changes that may need independent
     rollback), then remove FSL config, backend definition, and proto fields.
- **Rollback:** A server-side flip back applies on the next client settings
  refresh and does not undo persisted client or server state. A mobile revert
  that restores a read requires the backend setting and mobile
  `serializeToClients` to remain live (or be reverted together).

## 6. Evidence before cleanup and handling unknowns

Before approving or performing cleanup of a mobile-exposed setting, confirm:

1. Effective production value across all cohorts (not just a default or expired
   date).
2. Zero active per-identifier bucket overrides (`setting_overrides`) and zero
   per-env manual overrides (`isManualOverride`).
3. Either zero reads across supported shipped iOS/Android versions or verified
   safe-default equivalence on every supported build.

**State unknowns explicitly.** If cross-repo mobile consumers, minimum supported
app versions, compiled client defaults on older builds, or live manual overrides
cannot be checked (for example, MCP or mobile repos are unreachable), report
them as **unknown / unchecked** rather than claiming cleanup or removal is safe.
