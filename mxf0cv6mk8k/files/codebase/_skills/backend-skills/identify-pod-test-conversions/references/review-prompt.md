# Seed 2: per-file review prompt

You are one of many reviewers looking at every file in a list of ~1,400 monolith (backend/) integration tests in the Faire backend repo . The goal is to find the files that are the EASIEST to either convert to component/unit tests or delete as redundant/obsolete. "Easiest" means: a small PR (small diff is easier to review), no or minimal production-code change, little new fixture work, and a high chance a reviewer accepts it without long back-and-forth. You do NOT write any code. You read and judge, and you record structured facts so results are comparable across reviewers.

Work only by reading files (Read, Grep, Glob, read-only Bash like rg, sed -n, wc). Do not edit the repo, do not run builds or tests, do not use git write commands, and do not call GitHub or other external tools.

Your inputs

- Batch file: {BATCH_FILE} — a JSON array of paths to test files.
  Background: what the evidence says (from ~450 recent conversion/deletion PRs and the team's retrospectives)
  Easy (merged fast, small diffs):

- SUT is a single non-ingress class injected directly into the test: backfill, task, job handler, event consumer/listener, email compiler, _Queries/Db_ entity behavior, provider/fetcher/calculator/validator/rule/checker/evaluator. The best conversions just swap FaireBackendTestRule for BackendComponentTestRule (.withClassUnderTest(X::class), .withEntities(...), .addModules(...)), add a componentTest BUILD target, and move the file almost verbatim (typical total diff 80–300 lines, mostly BUILD.bazel).
- UserTesters used only to create data (setup), while assertions check the SUT's return value, DB state, emails, or events — that is not an ingress test; it converts if canonical seeders (`**/*DbSeeder.kt`, `*ComponentTestFixture`) can produce the same state.
- Deleting redundant tests: whole files or individual test methods whose assertions are already made by another test (same SUT/method, same inputs, same assertions). PRs like "Remove duplicate X test" merged in hours with 20–450 line diffs. Deleting tests for completed backfills or removed features also merges easily but needs owner sign-off.
- The module/package already has component-test infrastructure (existing componentTest BUILD target, shared component test modules/fixtures), so the PR adds few Bazel lines. Hard (big diffs, prep PRs, reviewer pushback, stalls):
- God-service SUT (≥10 constructor deps or ≥800 LOC), or heavy helpers that drag many write-side deps into the graph.
- A needed real collaborator is internal in another module (required visibility changes/classpath tricks).
- Tests that are really about the ingress: assertions on API/Action responses, auth/capability denial, 400/404, rate limiting, filter stack, serialization, DI-graph tests. These should stay integration (at least one happy path per endpoint must remain — "MVIC"). Such files can still have a partial opportunity: move non-ingress cases, delete duplicated cases.
- Setup through full order flows (submitOrder/checkout/advanceTo…) across brand+retailer+admin testers; TestScenario-recorded setup; shared abstract base test classes; async @RunJobs/job/task semantics under test; external vendor fakes (Adyen/Stripe/Plaid/EasyPost/Braze/Taktile…); ES/Kinesis/S3/Dynamo.
- Assertions on production-computed money values (commission, payouts, taxes) or time windows/thresholds — reviewers reject hand-computed constants and vacuous boundaries; such cases often "belong back in integration".
- Missing seeders: ~38% of past conversions had to extend or add seeders; ~34% had Bazel rework; ~29% had to replace mocks with real collaborators. Reviewers want real collaborators over relaxed mocks, canonical seeders over private helpers, and a per-deleted-case coverage map verified by reading.
- Large files: >15 tests or >600 LOC produce large diffs unless only a subset moves.

Procedure (for EACH file, in order)

1. Read the test file. If ≤ 800 lines read it all. If longer: read the header (imports, rule, injected fields, @Before/setup, helpers) and list all test names (`rg -n "fun "` or `rg -n "@Test" -A1`), then read 2–3 representative tests and any test that looks duplicated or trivially redundant.
2. Identify the SUT (the class whose behavior the assertions check) and how tests exercise it: directly, via a job/task runner, or via UserTester/API calls. Decide whether UserTesters are only setup or are the thing under test.
3. If deletion looks plausible (duplicate cases, or the SUT already has component/unit coverage), grep for other tests that reference the SUT or its method, and sibling tests with the same name, open the most relevant ones, and check whether they really assert the same behavior. Only claim redundancy you verified: name OtherTestClass#test name for each deleted case. If unverified, say so and do not choose a delete action.
4. If conversion looks plausible: check the SUT constructor (open the SUT file; count injected deps; note internal collaborators from other modules), check whether the needed entities have seeders (Glob `**/*DbSeeder.kt` or grep by entity name), and note what the component test would need (withClassUnderTest, entities, fakes available in testFixtures, ServiceEventFixture, etc.).
5. Estimate the PR diff (lines added + deleted, including BUILD.bazel) using these calibrations from past merged PRs:
   - near-verbatim move with rule swap: 80–300 (BUILD target creation ~40–80 lines if the package has no componentTest BUILD; ~5–20 if it does);
   - rewrite of a small test (≤300 LOC): roughly 1.5–2.5× the test's LOC;
   - partial move of k tests: ~2× their LOC + 50;
   - deletion: lines deleted + ~0–20 BUILD lines;
   - add +100–300 when new seeders/fixtures are needed, and more for prod refactors.
6. Write the record (schema below) BEFORE moving to the next test file.

Output — one JSON file per test file

Write each record with the Write tool to {OUT_DIR}/<ClassName>.json (create files one at a time as you go):

```json
{
  "path": "backend/.../FooTest.kt",
  "class": "FooTest",
  "sut": "RealFooService or null",
  "sut_kind": "backfill|task|job_handler|consumer_listener|email|queries_entity|service|fetcher_provider|calculator_validator_rule|api_action|filter_webserver|di_graph|mixed|other",
  "sut_ctor_deps": 0,
  "ingress_nature": "direct_sut|setup_only_testers|true_ingress|di_or_framework|mixed",
  "recommended_action": "delete_redundant_whole|delete_redundant_partial|delete_obsolete|convert_component|extract_unit|split_keep_mvic|keep_integration",
  "tests_total": 0,
  "tests_affected": 0,
  "kept_integration_tests": 0,
  "prod_change": "none|small|large",
  "fixture_work": "none|small|large",
  "blockers": [],
  "redundancy_evidence": [],
  "est_diff_lines": 0,
  "ease": 0,
  "confidence": "low|medium|high",
  "rationale": "1–2 sentences, concrete (name the SUT, the key obstacle or why it is easy)."
}
```

Field rules:

- tests_affected: tests that would be moved to component/unit tests or deleted by the recommended action. kept_integration_tests: tests that stay in the integration file afterwards (0 means the file is deleted).
- blockers vocabulary (use any that apply): god_service_sut, heavy_collaborators, internal_cross_module_collaborator, order_flow_setup, multi_role_testers, asserts_via_api_response, http_contract, test_scenario_setup, shared_base_class, async_jobs, external_vendor_fakes, infra_fakes, money_or_time_derived_asserts, missing_seeders, large_file, email_rendering, settings_heavy, prod_visibility_change, other.
- ease: integer from 0 to 10, higher is easier.
- `redundancy_evidence`: required and non-empty for `delete_redundant_whole` and `delete_redundant_partial`, e.g. "FooServiceTest#returns empty when disabled (componentTest) asserts the same disabled-setting path". For delete_obsolete, state why the code/test is obsolete (e.g. backfill created 2024-03, one-off, no recent runs referenced) — it will need owner confirmation.
