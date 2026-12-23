# Settings Trial Optimization

Selective settings trial abortion: instead of failing all concurrent trials when a Datadog monitor trips, only fail trials whose settings are actually used by the affected service or its transitive dependents.

## Agent Instructions

When a user asks about this system, follow the guidance below based on what they're investigating:

- **"Why was my trial aborted?"** — Check the Trial Abortion Flow table to determine which mode fired. If the Datadog webhook carried a `serviceName`, walk through `filterTrialsByAffectedServices()`: confirm the dependency graph was loaded, check `AffectedServices.affected` (BFS callers) and `AffectedServices.known` (services present in the graph — any usage service absent from `known`, such as `core`, aborts the trial), and confirm whether the DynamoDB usages table had an entry for the setting.
- **"Why wasn't my trial aborted when I expected it to be?"** — The most common causes are: (1) the dependency graph didn't include the monitored service (filtered to only `settings-monitor:true` tagged services), (2) the setting usages table had no entry for the setting (7-day TTL may have expired, or the FSL pipeline didn't run), or (3) the Datadog webhook didn't send a `serviceName` and blind-abort mode wasn't triggered.
- **"How do I debug the dependency graph?"** — Start with `ServiceDependencyGraphParser` and `S3ServiceDependencyGraphLoader`. Check the S3 bucket `faire-{region}-{env}-service-dependency-graph` for recent files, and check `RealDatadogServiceDependenciesService` to see which services are being included.
- **"How do I debug missing setting usages?"** — Check that the FSL pipeline (`process_fsl_updates`) ran for the relevant PR and that `find_setting_services.py` found the setting in the codebase. The DynamoDB table has a 7-day TTL, so entries for older settings will expire.
- **Modifying trial abortion logic** — Start in `RealSettingTrialService.kt`. The three modes are clearly separated; the selective path goes through `filterTrialsByAffectedServices()`. Use the Key Files table to navigate related components.

## Background

Design doc: [Settings Trial Optimization](https://www.notion.so/faire/Settings-Trial-Optimization-2fc2efb5c25a8028b339fd311b6b96fa)

Settings trials run in a shared environment. Before this project, any `settings-monitor:true` Datadog monitor triggering would abort every concurrent trial — even ones for settings completely unrelated to the monitored service. This project adds a dependency graph lookup so only relevant trials are aborted.

## Architecture: Two Data Sources

### 1. Service Dependency Graph (S3)

- **Built by** `BuildServiceDependencyGraphTask` — a scheduled task that calls Datadog for all service-to-service call relationships
- **Filtered to** only services tagged `settings-monitor:true` + `env:{envName}` in Datadog (via `RealDatadogServiceDependenciesService`)
- **Stored in** S3 bucket `faire-us-east-1-{env}-service-dependency-graph` as `service-dependency-graph-{timestamp}.json` (only uploaded from the primary region, us-east-1)
- **Structure**: `{ "dependencies": { "serviceA": ["serviceB", "serviceC"], ... } }` where a key calls its values
- **Inverse map** (`dependents`) is computed at load time: callee → set of callers

### 2. Setting Usages (DynamoDB)

- **Populated by** the FSL CI pipeline (`ci_bazel_utils process_fsl_updates`) on every PR that modifies FSL config
- **How**: calls `scripts/find_setting_services.py`, which scans all production `.kt` files and finds which settings are referenced; service name is derived from the first path component of each file
- **Table**: `tools2.settings-boss.settings_usages`
  - Partition key: `environment` (staging / prerelease / production)
  - Sort key: `settingName`
  - Attribute: `services: [list of service names]`
  - TTL: 7 days

## Trial Abortion Flow

Entry point: `RealSettingTrialService.abortSettingTrials()` — three modes:

| Trigger                               | Mode                         | Behaviour                                    |
| ------------------------------------- | ---------------------------- | -------------------------------------------- |
| GitHub abort button                   | Manual (repo + prNumber set) | Abort only that PR's trials; no graph lookup |
| Datadog webhook with `serviceName`    | Selective                    | Call `filterTrialsByAffectedServices()`      |
| Datadog webhook without `serviceName` | Blind                        | Abort all ongoing trials                     |

### `filterTrialsByAffectedServices()` — step by step

1. **Load graph** via `ServiceDependencyGraphParser.findAffectedServices(serviceName, envName)` → returns `AffectedServices(affected, known)`:
   - Tries the 5 most recent S3 files; falls back to building from Datadog if none succeed
   - Seeds BFS with `serviceName`, `{serviceName}-web`, `{serviceName}-worker` (whichever are in the graph)
   - Traverses the `dependents` map (inverse edges) to collect `affected` (the monitored service plus all services that transitively call it) and records `known` (every service present in the dependency graph)
   - Normalizes both sets by stripping `-web` / `-worker` suffixes so names align with DynamoDB keys
2. **Load setting usages** from DynamoDB for every setting across all ongoing trials
3. **Filter**: keep a PR's trial if at least one of its settings has a recorded usage service matching `AffectedServices.mayBeAffected(usageService)` (`usageService in affected || usageService !in known`)
4. **Conservative fallback rules**:
   - Setting absent from usages table → abort its trial (treat as unknown)
   - Setting usage names a service absent from the dependency graph (`usageService !in known`) → abort its trial (treat as unknown; e.g., usages under shared directories like `core/` are recorded as `"core"` and never appear in the Datadog graph, so core-only settings always abort)
   - Graph unavailable / empty for this environment → abort all trials
   - Any exception → abort all trials

## Key Design Decisions

- **Datadog as graph source, not build files**: Datadog reflects runtime call relationships and was already available ([service map](https://faire.datadoghq.com/software?env=production&fromUser=true&view=map)).
- **Conservative on missing data**: safety guarantee is preserved — when in doubt, abort.
- **`envName` ≠ injected `env`**: settings-boss runs on `tools2` but manages trials for `staging`/`production`. Always pass the FSL environment as `envName` to graph/DynamoDB lookups, not the pod's own environment.
- **Manual aborts bypass the graph**: clicking the GitHub abort button always aborts all of a PR's own trials and is unaffected by this feature.

## Key Files

| Component                                | Path                                                                                                      |
| ---------------------------------------- | --------------------------------------------------------------------------------------------------------- |
| Trial abortion entry point               | `settings-boss/src/main/kotlin/com/faire/settings_boss/services/RealSettingTrialService.kt`               |
| Graph loading + BFS traversal            | `settings-boss/src/main/kotlin/com/faire/settings_boss/services/ServiceDependencyGraphParser.kt`          |
| Affected/known service filter model      | `settings-boss/src/main/kotlin/com/faire/settings_boss/services/AffectedServices.kt`                      |
| Graph data model                         | `settings-boss/src/main/kotlin/com/faire/settings_boss/services/ServiceDependencyGraph.kt`                |
| S3 graph loader                          | `settings-boss/src/main/kotlin/com/faire/settings_boss/services/S3ServiceDependencyGraphLoader.kt`        |
| Datadog graph builder                    | `settings-boss/src/main/kotlin/com/faire/settings_boss/services/RealDatadogServiceDependenciesService.kt` |
| Scheduled graph build task               | `settings-boss/src/main/kotlin/com/faire/settings_boss/tasks/BuildServiceDependencyGraphTask.kt`          |
| S3 upload job handler                    | `settings-boss/src/main/kotlin/com/faire/settings_boss/jobs/UploadServiceDependencyGraphJobHandler.kt`    |
| Setting usages DynamoDB accessor         | `settings-boss/src/main/kotlin/com/faire/settings_boss/persistence/SettingUsagesDynamoDbDataAccessor.kt`  |
| Python script: find services per setting | `scripts/find_setting_services.py`                                                                        |
| FSL CI pipeline (populates DynamoDB)     | `ci_bazel_utils process_fsl_updates`                                                                      |

## Metrics

- `SettingTrialPotentialAbortedMetric` — trials that _could_ be aborted (denominator for false-positive rate) ([chart](https://faire.datadoghq.com/dashboard/5rm-skd-tek/code-review-dashboard?fullscreen_widget=7700784087628941))
- `SettingTrialAbortedMetric` — trials actually aborted (both `isAutoAborted` true/false)
- `faire.pr_bot.setting_trial_abortion_false_positive` — user-reported false positives ([chart](https://faire.datadoghq.com/dashboard/5rm-skd-tek/code-review-dashboard?fullscreen_widget=6637924955658166)); PR Bot asks "was this abortion a false positive?" alongside its trial-failure notification, and the author presses Yes (shouldn't have been aborted) or No (correctly aborted). Treat with caution: under-reporting and incorrect responses are common, so this is a directional signal rather than a precise measure.
- Primary dashboard: [Setting Trial Abortion Rate](https://faire.datadoghq.com/dashboard/5rm-skd-tek/code-review-dashboard)
