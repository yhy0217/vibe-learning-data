# Code search guide: iOS

How to search the iOS checkout for PR research (`references/pr.md`). Every command runs from the checkout
root. The skill says what to find and how to judge it; this file says how to search for it.

## Code

- Source is Swift: search `--include="*.swift"`.
- Leave out Bazel outputs and dot-directories in every repo-wide search (`--exclude-dir='bazel-*'
--exclude-dir='.?*'`). Dot-directories hold agent worktrees and skill fixtures with real `.swift`
  files, not app callers. Write `'.?*'`, never `'.*'`: grep applies `--exclude-dir` to the starting
  `.` too, so `'.*'` silently returns zero hits.
- Tests live under each module's `Tests/` folder; SwiftUI previews and snapshot tests are not callers.
- Protobuf and Mockolo types are generated at build time: a search for a proto-shaped or mock-shaped
  symbol may find only its call sites.

## Apps

The platform's **Apps** are `retailer` and `brand`, and a plan may hold scenarios for both. Record
each surface's app from where its screen lives:

- `Apps/Retailer/` is `retailer`, and `Apps/Brand/` is `brand`.
- A screen in a shared module (under `Modules/`) belongs to each app whose code uses that module.
  Search each app's sources for the module's import, and record one surface per app that reaches the
  changed screen:

  ```bash
  grep -rln "import <ModuleName>" Apps/Retailer Apps/Brand --include="*.swift"
  ```

- When no search settles it, record the surface in both apps and say so in `evidence`.

## Callers and reachability

Caller search for a new or shared type, setting, or route:

```bash
grep -rn "<NewType>\|<newSetting>\|<RouteName>" --include="*.swift" . \
  --exclude-dir='bazel-*' --exclude-dir='.?*'    # then subtract the diff's own files and tests
```

Not a caller on its own: a `Route` registration with nothing constructing it and no
`NavigationIntent` mapping, a `SettingName` static nobody reads, a ViewModel whose published state
never drives a content view, a proto field no Swift reads. Dependency injection binds a protocol to an
`Impl` through a `@Resolved` registration: trace to the registration before calling an `Impl` live.

Server-side values with no Swift call site, so a zero-hit search proves nothing: a server-driven UI
component type, an experiment bucket.

## Screens and view state

- Screens are SwiftUI views with an `@Observable` view model (MVVM; `ScreenView` and
  `ScreenViewModel`), reached through `Route` types. "Modification in place" covers a value inside an
  existing view, mapper, or view model.
- Entity-state walk: start from the screen's `@Observable` view model and follow what it composes — a
  repository, a `UseCase`, a mapper.
- Common entity-state shapes: an optional content state collapsing to empty or loading (a component
  disappears), or an `.isEmpty` or count check driving an empty-state branch.
- Common response-shape forms: an `if let` or `guard let` on an optional response field, an
  `.isEmpty` check on a server-sent list, a `switch` on which case a section arrived as.
- Admin: a Faire admin who signs into either app lands on that app's impersonation sheet instead
  of the tab bar: Impersonate (`ImpersonateView`) in Retailer, and impersonate-brand
  (`ImpersonationView`) in Brand. Each app's `AppScreenViewModel` presents it when the user state
  is `.adminLoggedIn`. Admin signs in with the shared admin account, never a seeded one.
- Viewports, for `viewports`: `mobile` (iPhone) and `tablet` (iPad); both apps run on both. Record
  both only when the changed code, or the view that renders it, branches on form factor:
  `@Environment(\.horizontalSizeClass)` or `verticalSizeClass`, `UIDevice.current.userInterfaceIdiom
== .pad`, the `isPad` helper (`Modules/FaireCommon/Sources/Device/UserInterfaceIdiom.swift`, read
  as `deviceInfo.uiIdiom.isPad`), `ViewThatFits`, or a `GeometryReader` width breakpoint. Cite the
  `file:line` of the branch in `evidence`. Otherwise leave `viewports: []`, so a change with no
  form-factor branch runs once, on iPhone. Leave `dimensions` `null`: iOS runs on fixed simulator
  device types, not arbitrary sizes.

  ```bash
  grep -nE 'horizontalSizeClass|verticalSizeClass|userInterfaceIdiom|isPad\b|ViewThatFits|GeometryReader' \
    <changed files and the views that render them>
  ```

## Links

Only `retailer` opens links in agentic testing. Execute opens them through the app's custom URL
scheme, which `URISchemeHandler` (`Apps/Retailer/Modules/DeepLinks`) turns into the same `https`
link an email or push opens, so the same handlers run. Each handler conforms to `DeepLinkHandler`
and claims URLs in `canHandle(_:)`; its doc comment usually lists the URL shapes. `brand`'s default
root drops custom-scheme links, so a `brand` surface never gets an `entry_route`.

Find the handler that opens the changed screen, then read its `canHandle(_:)` and `handle(_:router:)`:

```bash
grep -rlE --include="*.swift" ":\s*DeepLinkHandler\b" Apps/Retailer --exclude-dir='bazel-*' \
  --exclude-dir='.?*' | grep -v "/Tests/" | xargs grep -ln "<the screen's Route or screen name>"
```

A handler is live only when the registrar registers it:

```bash
grep -rn "registerHandler(<HandlerName>" Apps/Retailer --include="*.swift" | grep -v "/Tests/"
```

The `entry_route` is the path `canHandle(_:)` accepts, with no host, locale prefix, or query string:
`/year-in-review/2026`. When `handle(_:router:)` sends some states somewhere else (to Home when a
setting is off), record each outcome with its condition in `link_destinations`, read from the handler.

## Strings

The text on screen comes from `L10n`, generated from the English `.strings` files: `L10n.Brand.brandValues`
reads the key `BRAND.BRAND_VALUES` (each part in upper snake case, joined by dots) in an
`en.lproj/*.strings` file, or `*.stringsdict` for plurals. Read the value, not the symbol.

```bash
grep -rn 'BRAND\.BRAND_VALUES[<"]' --include='*.strings' --include='*.stringsdict' Apps Modules | grep '/en.lproj/'
```

## Settings

Settings are `SettingName` statics declared in `SettingDeclarations/` folders
(`Modules/Experiments/Sources/SettingDeclarations/`, and each app's
`Modules/SettingsKit/Sources/SettingDeclarations/`):

```swift
static let enableBrandMarketplaceLeads = SettingName(
  key: "ENABLE_BRAND_MARKETPLACE_LEADS_260114",
  ...
)
```

Code reads them through `SettingsReader` — `settingsReader.boolValue(for: .enableBrandMarketplaceLeads)`,
`numberValue(for:)`, `stringValue(for:)`, `getStringList(for:)`, or `setting: .name` in the enum and
proto readers. **The key** for `setting_overrides_found` is the `key:` string (here
`ENABLE_BRAND_MARKETPLACE_LEADS_260114`), never the Swift name. Name the static, then map it:

```bash
setting_names() {
  grep -oE '(boolValue|numberValue|stringValue|getStringList)\(for: *\.[a-zA-Z0-9_]+|setting: *\.[a-zA-Z0-9_]+|SettingName\.[a-z][a-zA-Z0-9_]+' \
    | grep -oE '[a-zA-Z0-9_]+$' | sort -u
}
setting_key() {
  grep -rh -A2 "static let $1 = SettingName(" --include='*.swift' Modules Apps \
    | grep -oE 'key: "[^"]+"' | head -1 | sed -E 's/key: "(.*)"/\1/'
}
```

A name with no declaration is not a setting (a `setting:` label on something else): drop it.

Diff extract — every setting on added and unchanged lines, as keys:

```bash
gh pr diff "$PR" | grep -v '^-' | setting_names | while read -r n; do k=$(setting_key "$n"); [ -n "$k" ] && echo "$n $k"; done
```

Sweep — the changed files read whole at the PR head, minus tests, plus the caller-chain files:

```bash
FILES="$(gh pr diff "$PR" --name-only | grep -v '/Tests/') <caller-chain files>"
grep -snE '(boolValue|numberValue|stringValue|getStringList)\(for: *\.|setting: *\.' $FILES    # read each hit's condition
cat $FILES 2>/dev/null | setting_names | while read -r n; do k=$(setting_key "$n"); [ -n "$k" ] && echo "$n $k"; done
```

Control search — the pattern where settings are known to exist:

```bash
grep -rlE 'boolValue\(for: *\.' --include='*.swift' Apps Modules --exclude-dir=Tests | wc -l
```

Removed keys — on removed lines, and no longer anywhere in the changed files:

```bash
changed() { gh pr diff "$PR" --name-only | grep -v '/Tests/'; }
comm -23 <(gh pr diff "$PR" | grep '^-' | setting_names) <(changed | xargs cat 2>/dev/null | setting_names) \
  | while read -r n; do echo "$n $(setting_key "$n")"; done
```

## API surface

The app calls the backend through the `Networking` module over protobuf endpoints. A backend anchor is
a new `ProtoRequest` or service method that is implemented and consumer-reachable, a renamed endpoint
or proto field, or a proto message an app-reachable layer consumes.

## Hints

- New `SettingName` entry → search for the static and its `key:` string; does anything read it?
- New `Route` or destination type → search for construction, the `NavigationIntent` mapping, and the
  route registry registration, not just the struct.
- New SwiftUI `View` or Slate component → search for call sites outside previews and snapshot tests.
- New proto field after a refresh → search for the field name across `*.swift` (generated types may
  only appear at call sites).
- Newly added loaded-state UI → read what the `@Observable` view model publishes; a state that never
  reaches a content case means the view is unreachable regardless of diff size.
- Only `accessibilityLabel` or an accessibility hint changed → no visual delta.
- Changed code, or the view that renders it, reads `horizontalSizeClass` or `isPad` → record `mobile`
  and `tablet` viewports. A logic-only change with no form-factor branch → `viewports: []`.
