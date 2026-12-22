"""Shared JVM deps for layout component tests and component test support library."""

# Shared deps except ``//layout/layout-migrating/.../layout_migrating`` (main library): that target
# must not appear in both ``deps`` and ``associates`` on the same ``kt_jvm_test``. Monolith
# component tests depend on it; layout-migrating component tests associate it instead.
LAYOUT_COMPONENT_TEST_DEPS_WITHOUT_LAYOUT_MIGRATING_MAIN_AND_TEST_FIXTURES = [
    "//core/core-cache/src/testFixtures/kotlin:core_cache",
    "//core/core-clock/src/testFixtures/kotlin:core_clock",
    "//core/core-env/src/testFixtures/kotlin:core_env",
    "//core/core-localization/src/testFixtures/kotlin:core_localization_test_fixtures",
    "//core/core-money/src/testFixtures/kotlin:core_money",
    "//core/core-observability/src/testFixtures/kotlin:core_observability",
    "//core/core-session/src/main/kotlin:core_session",
    "//core/core-settings/src/main/kotlin:core_settings",
    "//core/core-test-infrastructure/src/main/kotlin:core_test_infrastructure",
    "//core/vendor/amazon/dynamodb/dynamodb-fake/src/main/kotlin:dynamodb_fake",
    "//core/vendor/amazon/s3/src/testFixtures/kotlin:s3",
    "//layout/layout-migrating/layout-migrating-settings/src/main/kotlin:layout_migrating_settings",
    "//layout/src/testFixtures/kotlin:layout",
    "//misk-core/src/testFixtures/kotlin:misk_core",
    "//search/search-client/src/main/kotlin:search_client",
    "//search/search-client/src/testFixtures/kotlin:search_client",
    "@maven//:io_mockk_mockk_jvm",
    "@maven//:org_assertj_assertj_core",
    "@maven//:org_jetbrains_kotlin_kotlin_stdlib",
    "@maven//:org_junit_jupiter_junit_jupiter_api",
]

LAYOUT_COMPONENT_TEST_DEPS_WITHOUT_LAYOUT_MIGRATING_MAIN = (
    LAYOUT_COMPONENT_TEST_DEPS_WITHOUT_LAYOUT_MIGRATING_MAIN_AND_TEST_FIXTURES + [
        "//layout/layout-migrating/src/testFixtures/kotlin:layout_migrating_test_fixtures",
    ]
)

LAYOUT_COMPONENT_TEST_DEPS = LAYOUT_COMPONENT_TEST_DEPS_WITHOUT_LAYOUT_MIGRATING_MAIN + [
    "//layout/layout-migrating/src/main/kotlin:layout_migrating",
]
