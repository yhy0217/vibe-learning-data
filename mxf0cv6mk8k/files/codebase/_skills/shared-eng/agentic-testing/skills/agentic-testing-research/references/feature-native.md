# Feature research: native clients

Researches the iOS and Android behavior of a feature, so the summary shows what each client does.
Nothing here is executed: native behavior is research for the plan's native test bundles and for the
team to compare with web.

## When to run

Run one pass for `Faire/ios` when `run.json.feature.repos` has it, or when a setting is exposed to
the retailer or brand iOS app. Run one pass for `Faire/android` when `repos` has it, or when a
setting is exposed to the retailer or brand Android app. Do not run a pass for a platform that has
neither. The passes can run in parallel. When a repository is not reachable, put it in
`skipped_repos` and write no file for it.

## Rules

- Read only. Do not run the app.
- Read the code on the default branch: a local checkout when one exists, otherwise the GitHub tools
  (also for tags and releases).
- Give a `file:line` for each claim. Mark a claim you cannot confirm `UNVERIFIED`. Do not guess.
- A label in a brief or PR is a claim. Confirm each label in the client strings. When the text comes
  from the backend, also confirm it in the backend strings.

## Procedure

1. Find the setting declaration by searching the repository for the setting key. On iOS also search
   the camelCase name (such as `enableFooBar`); iOS declarations are `SettingName+*.swift` files under
   `SettingsKit/Sources/SettingDeclarations`. Android declarations are in
   `faire/libraries/Settings/src/main/java/com/faire/settings/UserSetting.kt`. Record its type,
   default, minimum-version argument, and display name.
2. Find each read site. Record the entry point, the route or screen, whether the read assigns the
   variant, and when it happens (screen load or tap).
3. Find each entry point of the feature: banners, deep links, shop or brand pages, and server-driven
   (Conductor or SDUI) surfaces. Record the control path and the treatment path for each.
4. Record how the surface is shown (sheet, dialog, full screen), how the user closes it, and what the
   user sees while loading, on empty content, and on failure.
5. Record the visible text. Write which strings come from the client and which from the backend, and
   give the key of each backend string.
6. Record each analytics event: name, trigger, and parameters.
7. Record how a tester forces each arm, and whether a minimum app version gates the feature. Record
   which non-default locales ship every visible string (the client string files, and the backend key
   for a backend string), whether the surface shows an amount or country-specific content, and how a
   tester sets the app language (device language, in-app setting, or "none found").
8. Find the PRs for the feature. For each merged PR, find the first release tag that contains it. Write
   a version table: app version, then what the user sees. Do this when a later PR changed the
   behavior. When you cannot list tags, write the table as `UNVERIFIED`.
9. List the existing unit, snapshot, and UI tests.
10. Compare the client with web. Record each difference in layout, text, timing, and failure behavior.

## Output

Each pass writes only its own file: `$RESEARCH_DIR/native-research/ios.md` for `Faire/ios`, or
`$RESEARCH_DIR/native-research/android.md` for `Faire/android`. Use these sections: Overview, PRs,
Verified components, Entry points and journeys, Visible text, Analytics, Preconditions and gates,
Version table, Existing tests, Differences from web, Discrepancies, Open questions, Sources.

In `research.json`, add each native PR to `sources` (`kind: "pr"`) and one `clients` entry for the
repository: `client`, `researched`, `notes_file`, and `min_app_version` when a source gives one. For a
skipped repository set `researched` to `false` and give `skipped_reason`. Add the file to `artifacts`
as `native_research_ios` or `native_research_android`.

Also produce the content for the client's subsection of **Per-client research** in `research.md`,
under these headings: Entry points, How to force each arm, Test hooks, Visible text (client and
backend), Load and failure states, Preconditions and version gate, Locales and language setup, Data
and fixtures. Under Locales and language setup write: **Evidence-backed non-default locales** (locale
codes where every visible string was checked and is present, "none found", or "UNVERIFIED"), **Shows
amount or country content** (yes or no, with the formatter), and **Language setup** (the exact way
to set the app language, or "none found").
