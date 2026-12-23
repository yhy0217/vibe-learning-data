# Code search guide: Android

How to search the Android checkout for PR research (`references/pr.md`). Every command runs from the
checkout root. The skill says what to find and how to judge it; this file says how to search for it.

## Code

- Source is Kotlin: search `--include="*.kt"`.
- Leave out `build` and dot-directories in every repo-wide search (`--exclude-dir=build
--exclude-dir='.?*'`). Dot-directories hold agent worktrees and skill fixtures with real `.kt` files,
  not app callers. Write `'.?*'`, never `'.*'`: grep applies `--exclude-dir` to the starting `.` too,
  so `'.*'` silently returns zero hits.
- Tests live under `src/test/` and `src/androidTest/`; previews and screenshot tests are not callers.

## Apps

The platform's **Apps** are `retailer` and `brand`, and a plan may hold scenarios for both. Record
each surface's app from where its screen lives:

- `retailer/` (the `RetailerApp` module and its `features/` and `libraries/`) is `retailer`, and
  `brand/` (`BrandApp` and its `features/` and `libraries/`) is `brand`.
- A screen in shared code (under `faire/`) belongs to each app whose modules depend on it. Search
  each app's build files for the shared module's name, and record one surface per app that reaches
  the changed screen:

  ```bash
  grep -rln "<shared module name>" retailer brand --include="build.gradle.kts"
  ```

- When no search settles it, record the surface in both apps and say so in `evidence`.

## Callers and reachability

Caller search for a new or shared type, setting, or route:

```bash
grep -rn "<NewType>\|<NEW_SETTING>\|navigateTo<Route>" --include="*.kt" . \
  --exclude-dir=build --exclude-dir='.?*'    # then subtract the diff's own files and tests
```

Not a caller on its own: a NavHost route registration with nothing constructing its Arguments, a
`UserSetting` entry nothing reads, a ViewModel whose stream never emits a content state, a proto field
no Kotlin reads.

Server-side values with no Kotlin call site, so a zero-hit search proves nothing: an SDUI
`component_type` string, an experiment bucket.

## Screens and view state

- Screens are Jetpack Compose composables driven by a ViewModel (Phoenix MVVM). "Modification in
  place" covers a value inside an existing composable, mapper, or ViewModel.
- Entity-state walk: start from the screen's `buildViewStateStream()` and follow what it composes —
  a repository stream, a `UseCase`, a `Mapper`.
- Common entity-state shapes: an `Optional<ViewState>` collapsing to `None` (a component disappears),
  or a `.isEmpty()` or count check driving a `ListViewState.Empty` branch.
- Common response-shape forms: `searchConfig?.let { … }`, `optionGroups.isNotEmpty()`, a `when` on
  which oneof a section arrived as.
- Admin: a Faire admin who signs into either app lands on that app's impersonate screen instead
  of Home: retailer-search in Retailer (`LaunchBootstrapUseCase.handleAdminUserType`), and
  impersonate-brand in Brand (`ShowImpersonateBrandScreenUseCase`). Admin signs in with the shared
  admin account, never a seeded one.

## Links

Only `retailer` opens links from outside the app: `RetailerApp`'s `DeepLinkActivity` claims `https`
links on the build's host, and each `DeepLinkHandler` (`retailer/libraries/DeepLinkApi`) claims the
paths its `canHandle` accepts. `brand` declares no intent filter for links (its deep links arrive
only in push payloads), so a `brand` surface never gets an `entry_route`.

Find the handler that opens the changed screen, then read its `canHandle` and `handle`:

```bash
grep -rlE --include="*.kt" ":\s*DeepLinkHandler\b" retailer --exclude-dir=build --exclude-dir='.?*' \
  | xargs grep -ln "<the screen's Arguments or navigation model>"
```

A handler is live only when a Hilt module binds it `@IntoSet` as a `DeepLinkHandler`, and the app's
manifest claims the path's first segment. Without that claim, Android opens the link in the browser
and the handler never runs:

```bash
grep -rn --include="*.kt" "<HandlerName>" retailer --exclude-dir=build --exclude-dir='.?*' \
  | grep -v "/src/test/"    # the @IntoSet binding
grep -n '/<first segment>' retailer/RetailerApp/src/main/AndroidManifest.xml
```

The `entry_route` is the path `canHandle` accepts, with no host, locale prefix, or query string:
`/year-in-review/2026`. When `handle` sends some states somewhere else (to Home when a setting is
off), record each outcome with its condition in `link_destinations`, read from `handle`.

## Strings

The text on screen comes from string resources: `R.string.<name>` reads
`<string name="<name>">` in a `src/main/res/values/strings.xml` (`CommonStrings`, `RetailerStrings`,
`BrandStrings`). Read the value, not the name: `email_settings` shows "Email preferences".

```bash
grep -rn 'name="<name>"' --include=strings.xml . --exclude-dir=build --exclude-dir='.?*' | grep '/values/'
```

## Settings

Settings are entries of `enum class UserSetting`
(`faire/libraries/Settings/src/main/java/com/faire/settings/UserSetting.kt`), referenced as
`UserSetting.<KEY>`, singular. There is no `UserSettings` type: that string only appears inside longer
names such as `UserSettingsRepository`, the interface that reads settings, so a search for
`UserSettings.` finds nothing. **The key** for `setting_overrides_found` is the bare enum name.

Diff extract — every key on added and unchanged lines:

```bash
gh pr diff "$PR" | grep -v '^-' | grep -o 'UserSetting\.[A-Z][A-Z0-9_]*' | sed 's/^UserSetting\.//' | sort -u
```

A key starts with a capital letter, which keeps `UserSetting.kt` (the enum's own file, in a diff
header) and `UserSetting.entries` from yielding an empty key.

Sweep — the changed files read whole at the PR head, minus tests, plus the caller-chain files:

```bash
FILES="$(gh pr diff "$PR" --name-only | grep -v '/src/test/\|/src/androidTest/') <caller-chain files>"
grep -sn 'UserSetting\.[A-Z]' $FILES    # read each hit's condition
grep -sho 'UserSetting\.[A-Z][A-Z0-9_]*' $FILES | sed 's/^UserSetting\.//' | sort -u
```

Control search — the pattern where settings are known to exist:

```bash
grep -rl 'UserSetting\.[A-Z]' --include='*.kt' . --exclude-dir=build --exclude-dir='.?*' | wc -l
```

Removed keys — on removed lines, and no longer anywhere in the changed files:

```bash
keys() { grep -o 'UserSetting\.[A-Z][A-Z0-9_]*' | sed 's/^UserSetting\.//' | sort -u; }
changed() { gh pr diff "$PR" --name-only | grep -v '/src/test/\|/src/androidTest/'; }
comm -23 <(gh pr diff "$PR" | grep '^-' | keys) <(changed | xargs cat 2>/dev/null | keys)
```

## API surface

The app calls the backend through Retrofit interfaces with protobuf request and response types. A
backend anchor is a new Retrofit function that is implemented and consumer-reachable, a renamed
endpoint or proto field, or a proto message an app-reachable layer consumes.

## Hints

- New `UserSetting` entry → search for the enum name; does anything read it?
- New Route or Arguments type → search for construction and `navigateTo`, not the NavHost registration.
- New composable or component → search for call sites outside previews and screenshot tests.
- New proto field after a version bump → search for the field name across `*.kt`.
- Newly added loaded-state UI → read what `buildViewStateStream()` emits; `Observable.never()` or a
  stream that never reaches a content state means the view is unreachable regardless of diff size.
- Only `contentDescription` changed → no visual delta.
