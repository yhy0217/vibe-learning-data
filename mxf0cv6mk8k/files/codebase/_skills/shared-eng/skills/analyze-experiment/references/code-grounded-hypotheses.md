# Code-Grounded Hypothesis Enrichment

Phase 7 hypothesis confidence is much stronger when a metric anomaly is matched
to a specific line in the rollout PR. After Phase 3 has captured the rollout PR
diff(s) and after `run_property_analysis` and `validate_metric_tracking` have
produced findings, walk this checklist and emit `code_grounded_signals` entries
for each hit.

## How to use this file

1. For each rollout PR in `implementation_prs`, fetch the diff via
   `github-remote:fetch_github_pull_request` (returns `files` with patches).
2. Run the regex / pattern search across each touched file's added lines (the
   `+` side of the diff).
3. For each pattern that matches, emit a `code_grounded_signals` entry mapping
   the finding to the hypothesis it supports and an evidence strength.
4. Use these signals to upgrade `top_hypothesis.confidence` from MEDIUM toward HIGH **only
   when** Phase 7.5 `hypothesis_evidence[hypothesis].can_reach_high` is true and
   `supporting_evidence[]` cites the matching `evidence_id`s (see `evidence-collection.md`).
   A STRONG code-only match without mandatory tool evidence **caps at MEDIUM**.

`evidence_strength`:

- `STRONG`: the pattern is the obvious cause of the regression and there's a
  matching data signal (e.g. `country === 'GB'` conditional + property analysis
  shows UK -22%).
- `MODERATE`: the pattern is consistent with the regression but the data signal
  is partial.
- `WEAK`: the pattern exists in the diff but doesn't match a data signal — keep
  as a "look here next" pointer.

## Pattern catalog

### `heterogeneous_audience_effect`: locale / currency / country conditionals

Treatment branches that gate behavior on a country, locale, or currency value
typically explain segment-driven losses surfaced by property analysis.

Search patterns (regex, applied to added lines):

- `\bcountry\s*[!=]==?\s*['"]\w+['"]`
- `\bcurrency\s*[!=]==?\s*['"]\w+['"]`
- `\bregion\s*[!=]==?\s*['"]\w+['"]`
- `\bmarketplace\s*[!=]==?\s*['"]\w+['"]`
- `\bi18n\.locale\b`
- `\blocale\s*[!=]==?`
- `\bisInternational(Retailer|User|Brand)?\(`
- `\bisEU\(|\bisEEA\(|\bisCanadian\(|\bisAustralian\(`
- Backend Java/Kotlin: `MarketplaceCountry\.`, `Currency\.\w+\b`,
  `\.country\(\)\s*\.equals\(`

For each match, also check the corresponding `else` / fallback branch — does it
silently fall through? If so, the international segment is getting a
worse-than-control experience and the hypothesis is `heterogeneous_audience_effect`
(STRONG when paired with property analysis).

### `tracking_gap`: removed or guarded tracking calls

Treatment branches that drop or conditionally skip a `track()` / `logEvent()` /
`Analytics.log()` call cause `tracking_gap` even when the user-visible behavior
is correct.

Patterns:

- Lines deleted (`-` side) that match: `\btrack\(`, `\banalytics\.track\(`,
  `\buseTrackEvent\(`, `\blogEvent\(`, `\bAnalytics\.log\(`, `\bemit\(`.
- Lines added (`+` side) that wrap the same calls in a new conditional, e.g.
  `if (someTreatmentFlag)` or `if (!isControl)`.
- The condition added around a tracking call mentions the experiment / setting
  name, but the original call was unconditional.

Pair with `tracking_validation.status: tracking_gap` for STRONG evidence. Without
the Phase 5.5 ratio confirmation, this is at most MODERATE.

### `perf_regression`: new async / lazy / blocking paths

Patterns:

- New `await` on a critical render path (`+\s*await\s+\w+`).
- New `lazy(` / `React.lazy(` / `dynamic import(` on a treatment surface.
- New `useEffect` that re-fetches on every render (`useEffect\(.*\)\s*$` with
  no dependency array).
- Backend: new synchronous DB or service call inside a hot loop (`for (...)
{ await ... }`).
- iOS/Android: new main-thread work or sync IO.

Pair with Datadog RUM regression (LCP/INP/TTFB) for STRONG evidence; without it,
MODERATE.

### `ux_regression`: removed CTAs, modals, components

Patterns:

- Removed JSX components, especially those mentioning `Cta`, `Button`, `Banner`,
  `Modal`, `Carousel`, or product-card primitives.
- Removed `href` / `to` props on links.
- Removed click handlers (`onClick`, `onPress`, `onTap`).
- Changed `disabled` from conditional to static `true`.
- Removed `onSubmit` or replaced with a no-op.

Pair with PostHog session sampling and Eppo click / engagement metric drop for
STRONG evidence.

### `wrong_audience`: changed targeting filters

Patterns to search inside FSL files
(`packages/*-settings-fsl/src/<SETTING_NAME>.fsl.ts`):

- Changes to `targetingFilters` array.
- Changes to `audience` or `segment`.
- New `trafficBps` value that doesn't match the PRD claim.
- Conditional FSL logic that targets a broader audience than the PRD documented.

Pair with Notion PRD audience claim mismatch for STRONG evidence.

### `implementation_bug`: risky patterns

Patterns:

- `null` / `undefined` access without optional chaining: `\.\w+\.\w+(?!\?)\b`
  on a value that comes from an API.
- `try/catch` that swallows errors: `\bcatch\s*\([^)]*\)\s*\{\s*\}` or
  `catch (...) { console\.(log|warn) }`.
- New `Math.random()` or `Date.now()` based logic in a render path (causes
  hydration mismatches).
- Off-by-one in array slicing: `\.slice\(0,\s*\d+\)` near a `.length`.
- Type assertions / `as any` / `as unknown as` introduced in treatment code.
- Race condition signals: `setTimeout` / `setInterval` added without cleanup.

Pair with Datadog error-rate increase or treatment-only stack traces for STRONG
evidence.

### `cannibalization`: shifted CTAs

Patterns:

- A primary CTA's destination changed (e.g. `to='/cart'` → `to='/checkout'`).
- A surface was moved into a different navigation group.
- A feature was promoted from secondary to primary, or vice versa.

Pair with an inverse-correlated metric pair in `variations[].metrics[]` (one
metric down by ~X%, related metric up by ~X%) for STRONG evidence.

### `mechanism_not_validated`: chain-breaking changes without metric moves

Usually driven by Phase 5.6 `mechanism_chain_validation` rather than diff greps alone. When
grepping for narrative support (optional):

- Feature flags that short-circuit impressions/clicks while still changing downstream UI.
- Experiment wiring that routes control users through a cached path while treatment hits a
  cold path — pair with Phase 11 bleed-through / logging checks, not HIGH unless
  `hypothesis_evidence.mechanism_not_validated.can_reach_high` is true.

## Output

For each match, emit a `code_grounded_signals` entry:

```yaml
- hypothesis: heterogeneous_audience_effect
  finding: "Treatment branch only runs for `country !== 'US'` retailers; falls
    through to legacy code path for the rest, while property analysis
    shows EU -30%, USA flat."
  repo: frontend
  path: src/foo/bar/SomeComponent.tsx
  line: 142
  snippet: "if (retailer.country !== 'US') { renderNewVariant() } else { renderLegacy() }"
  evidence_strength: STRONG
```

Multiple signals can support the same hypothesis. The `top_hypothesis.confidence`
should reflect the combined evidence **subject to Phase 7.5 gates**: one STRONG code signal
plus `can_reach_high` from `hypothesis_evidence` is enough for HIGH; STRONG code alone caps
at MEDIUM.

## Anti-patterns (do not emit)

- Style-only changes (CSS, prop renaming) unless they tie to a UX regression
  signal.
- Comment-only diffs.
- Test file changes — they don't run in production.
- Lockfile changes — they're noise in this context.
- Changes in files that are not on the treatment-only code path (e.g. shared
  utility changes that both arms execute).
