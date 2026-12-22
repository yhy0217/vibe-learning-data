"""Shared macro for layout-migrating unit tests (one Bazel package per Kotlin package)."""

load("//bazel/test:kt_jvm_test_faire.bzl", "kt_jvm_unit_test_faire")

_LAYOUT_MIGRATING_UNIT_TEST_DEPS = [
    "//core/core-clock/src/testFixtures/kotlin:core_clock",
    "//core/core-env/src/testFixtures/kotlin:core_env",
    "//core/core-localization/src/testFixtures/kotlin:core_localization_test_fixtures",
    "//core/core-logging/src/main/kotlin:core_logging",
    "//core/core-observability/src/testFixtures/kotlin:core_observability",
    "//core/core-session/core-session-api/src/main/kotlin:core_session_api",
    "//core/core-settings/src/main/kotlin:core_settings",
    "//core/core-test-infrastructure/core-test-infrastructure-datadog-product-area-tagger/core-test-infrastructure-datadog-product-area-tagger-junit4/src/testFixtures/kotlin:datadog_product_area_test_tagger_junit4",
    "//core/core-test-infrastructure/src/main/kotlin:core_test_infrastructure",
    "//layout/layout-migrating/layout-migrating-settings/src/main/kotlin:layout_migrating_settings",
    "//layout/layout-migrating/src/testFixtures/kotlin:layout_migrating_test_fixtures",
    "//layout/src/testFixtures/kotlin:layout",
    "//misk-core/src/testFixtures/kotlin:misk_core",
    "//search/search-client/src/main/kotlin:search_client",
    "@maven//:io_mockk_mockk_jvm",
    "@maven//:org_assertj_assertj_core",
    "@maven//:org_jetbrains_kotlin_kotlin_stdlib",
    "@maven//:org_junit_jupiter_junit_jupiter_api",
]

def layout_migrating_unit_test_faire(name, test_package, srcs = None, deps_extra = [], **kwargs):
    """Creates a kt_jvm_unit_test_faire for one Kotlin test package under layout-migrating."""
    _srcs = srcs if srcs != None else native.glob(["*Test.kt"], allow_empty = True)
    kt_jvm_unit_test_faire(
        name = name,
        srcs = _srcs,
        args = ["--select-package=" + test_package],
        associates = ["//layout/layout-migrating/src/main/kotlin:layout_migrating"],
        jvm_flags = [
            "--add-opens=java.base/java.lang=ALL-UNNAMED",
            "--add-opens=java.base/java.util=ALL-UNNAMED",
        ],
        resource_strip_prefix = "layout/layout-migrating/src/main/resources",
        resources = ["//layout/layout-migrating/src/main/resources:layout_migrating_resources"],
        deps = _LAYOUT_MIGRATING_UNIT_TEST_DEPS + deps_extra,
        **kwargs
    )
