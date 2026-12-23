# Trigger handler test: the pattern that passes detekt

Used by `taktile-xp-trigger` Step 3d. Validated on 2026-10-16 by building a throwaway "NBM clone"
handler test that passed all nine cases and detekt.

## Why not copy the NBM or B&M test

Both existing handler tests (`componentTest/.../limit_increase/nbm/TriggerNbmLimitIncreaseTaktileJobHandlerIntegrationTest`,
`componentTest/.../limit_increase/bm/TriggerBmLimitIncreaseTaktileJobHandlerTest`) are detekt
violations kept alive by the `detekt-baseline.xml` of their `componentTest` package
(`DoNotUseInstallOnceModule`, `NoBackendTestRuleInComponentTests`). A copy is a new violation
wherever it lands:

| Source set        | Rules a copy breaks                                                                                                                                |
| ----------------- | -------------------------------------------------------------------------------------------------------------------------------------------------- |
| `integrationTest` | `PreventMockKImportsInIntegrationTests` (no `mockk`), `DoNotUseInstallOnceModule`                                                                  |
| `componentTest`   | `NoBackendTestRuleInComponentTests` (no `FaireBackendTestRule`), `DoNotImportMockKMockingFunctionality` (no `verify`), `DoNotUseInstallOnceModule` |

## The setup

File: `backend/backend-net-terms/src/componentTest/kotlin/com/faire/net_terms/limit_increase/<flow>/Trigger<Flow>LimitIncreaseTaktileJobHandlerComponentTest.kt`.

```kotlin
private val evaluator = mockk<<Flow>LimitIncreaseEligibilityEvaluator>()
private val dataFetcher = mockk<<Flow>LimitIncreaseTaktileDataFetcher>()
private val client = mockk<LimitIncreaseTaktileClient>()

@TagProductArea(ProductArea.NET_TERMS)
internal class Trigger<Flow>LimitIncreaseTaktileJobHandlerComponentTest {
    @get:Rule
    val rule: FaireTestRule = BackendComponentTestRule.Builder()
        .addModules(
            BackendDbInfraTestModule,
            object : KAbstractModule() {
                override fun configure() {
                    bind<<Flow>LimitIncreaseEligibilityEvaluator>().toInstance(evaluator)
                    bind<<Flow>LimitIncreaseTaktileDataFetcher>().toInstance(dataFetcher)
                    bind<LimitIncreaseTaktileClient>().toInstance(client)
                }
            },
        )
        .withClassUnderTest(Trigger<Flow>LimitIncreaseTaktileJobHandler::class, mockTransitiveCollaborators = true)
        .addOverrideModules(
            object : KAbstractModule() {
                override fun configure() {
                    val fakeSettings = FakeSettings.create(definitions = setOf(TaktileLimitIncreaseSetting))
                    bind<Settings>().toInstance(fakeSettings)
                    bind<SettingsMutator>().toInstance(fakeSettings)
                    bind<FakeSettings>().toInstance(fakeSettings)
                }
            },
        )
        .build()

    @Inject
    private lateinit var settings: FakeSettings

    @Inject
    private lateinit var handler: Trigger<Flow>LimitIncreaseTaktileJobHandler

    @Before
    fun setUp() {
        clearMocks(evaluator, dataFetcher, client)
        settings.reset()
    }
}
```

Mock exactly what the handler injects (`handler.md`):

- **No evaluator:** drop the `evaluator` mock, its `bind` and its `clearMocks` argument.
- **A reused evaluator** (`evaluator.md` 2b, rung 1): mock `NbmLimitIncreaseEligibilityEvaluator` or
  `BmTaktileLimitIncreaseEligibilityEvaluator` instead of `<Flow>LimitIncreaseEligibilityEvaluator`.

Each piece is there for a reason:

- **The mocks are file-level** and cleared in `@Before`, because the component rule caches its
  injector across test methods. Use `every` only; `verify` is banned.
- **`mockTransitiveCollaborators = true`.** Without it, the auto-resolver tries to build real
  settings infrastructure and fails on missing Dynamo bindings.
- **The `FakeSettings` override is required.** The default component settings do not resolve
  `abTest` experiment buckets, so every case would skip with "outside the XP traffic cut".
  `TestSettingAssignmentModule` / `FakeSettingAssignmentRecorder` cannot be used here (they need
  Dynamo); `FakeSettings` records assignments itself.
- **The injected field must be named `settings`.** Detekt's
  `TestClassInjectedMemberMustFollowNamingConventions` rejects `fakeSettings`.

Also inject `Transactor` and `DbTaktileDecision.Factory` for seeding and reading decisions.

## The cases

Take all eight cases from the NBM test, renaming setting names, workflow types, bucketing strings and
the expected `JobRun` messages. With no evaluator, drop `skips on Ineligible without recording
assignment`, leaving seven. Change the mechanics:

| NBM test                                                                   | Component test                                                           |
| -------------------------------------------------------------------------- | ------------------------------------------------------------------------ |
| `@RunJobs` + `jobPublisher.publish(job)` + `jobRunResultsTracker…single()` | `with(handler.handle(job)) { assertThat(state)…; assertThat(message)… }` |
| `settingAssignmentRecorder.assertNoAssignments(X)`                         | `settings.assertNoAssignments(X)`                                        |
| `settingAssignmentRecorder.assertAssignments(X, retailerToken)`            | `settings.assertAssignments(X, retailerToken)`                           |
| `settingsMutator.writeConfiguration(…)` / `writeSingleValue(…)`            | `settings.writeConfiguration(…)` / `settings.writeSingleValue(…)`        |

Stub the calls with the hand-backs' signatures:

| Hand-back                          | Stub                                                                                             |
| ---------------------------------- | ------------------------------------------------------------------------------------------------ |
| fetcher not sent / scored in graph | `every { dataFetcher.produce(retailerToken, xpBucketing, any()) }`                               |
| fetcher passed in                  | `every { dataFetcher.produce(retailerToken, xpBucketing, SIGN_UP_PD_SCORE, any()) }`             |
| `<Flow>Eligibility` evaluator      | `every { evaluator.evaluate(retailerToken) } returns <Flow>Eligibility.Eligible`                 |
| `<Flow>EligibilityResult`          | `returns <Flow>EligibilityResult(<Flow>Eligibility.Eligible, SIGN_UP_PD_SCORE)`                  |
| reused NBM evaluator               | `returns NbmEligibilityResult(NbmEligibility.Eligible, SIGN_UP_PD_SCORE)`, as the NBM test does  |
| reused B&M evaluator               | `every { evaluator.evaluate(retailerToken, BmPopulation.<POP>) } returns BmEligibility.Eligible` |

`produce` has a defaulted `networkInformationDataOverride` parameter, and mockk needs a matcher for
it. Bucketing strings follow `handler.md` step 7, e.g. `"<XP>_LIMIT_INCREASE|TREATMENT|SHADOW"`.

Add one case the NBM test lacks: a recent decision of **another** workflow type for the same
retailer (seeded with `LimitIncreaseDecisionTestFixtures.insertDecision`) does not block this XP.
The re-trigger guard is per workflow type, and this case pins that.

## The BUILD file

`componentTest/.../limit_increase/<flow>/BUILD.bazel`, unless Step 2 already created it for the
evaluator test, in which case both tests share the target:

```starlark
load("//backend:detekt.bzl", "backend_detekt_test")
load("//bazel/test:kt_jvm_backend_component_test_faire.bzl", "kt_jvm_backend_h2_component_test_faire")

kt_jvm_backend_h2_component_test_faire(
    name = "backend_net_terms_limit_increase_<flow>_component_test",
    associates = ["//backend/backend-net-terms/src/main/kotlin:backend_net_terms"],
    auto_expand = False,
    package = "com.faire.net_terms.limit_increase.<flow>",
    deps = [
        "//backend/backend-component-test-infrastructure/src/testFixtures/kotlin:backend_component_test_infrastructure",
        "//backend/backend-net-terms/backend-net-terms-settings:backend_net_terms_settings",
        "//backend/backend-net-terms/src/testFixtures/kotlin:backend_net_terms",
        "//backend/backend-risk/backend-risk-api/src/main/kotlin:backend_risk_api",
        "//core/core-logging/src/main/kotlin:core_logging_product_area_tag_api",
        "//core/core-settings/src/testFixtures/kotlin:core_settings",
        "//protos/src/main/proto/faire/logging/core:faire_logging_product_area_jar",
        "@maven//:io_mockk_mockk_jvm",
        "@maven//:junit_junit",
        "@maven//:org_assertj_assertj_core",
    ],
)

backend_detekt_test(
    srcs = glob(["**/*.kt"]),
    main_kt_jvm_library = "//backend/backend-net-terms/src/main/kotlin:backend_net_terms",
)
```

Bazel prints "unused deps" hints for this target; they are advisory and can be ignored.
