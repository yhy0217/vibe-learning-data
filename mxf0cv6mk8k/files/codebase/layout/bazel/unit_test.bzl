"""Shared macro for layout unit tests (one Bazel package per Kotlin package)."""

load("//bazel/test:kt_jvm_test_faire.bzl", "kt_jvm_unit_test_faire")

_LAYOUT_UNIT_TEST_DEPS = [
    "//core/core-clock/src/testFixtures/kotlin:core_clock",
    "//core/core-env/src/testFixtures/kotlin:core_env",
    "//core/core-logging/src/main/kotlin:core_logging",
    "//core/core-observability/src/testFixtures/kotlin:core_observability",
    "//core/core-session/core-session-api/src/main/kotlin:core_session_api",
    "//core/core-settings/src/main/kotlin:core_settings",
    "//layout/layout-migrating/src/main/kotlin:layout_migrating",
    "//layout/layout-migrating/src/testFixtures/kotlin:layout_migrating_test_fixtures",
    "//layout/src/testFixtures/kotlin:layout",
    "//misk-core/src/testFixtures/kotlin:misk_core",
    "//search/search-client/src/main/kotlin:search_client",
    "@maven//:io_mockk_mockk_jvm",
    "@maven//:org_assertj_assertj_core",
    "@maven//:org_jetbrains_kotlin_kotlin_stdlib",
    "@maven//:org_junit_jupiter_junit_jupiter_api",
]

def layout_unit_test_faire(name, test_package, srcs = None, deps_extra = [], **kwargs):
    """Creates a kt_jvm_unit_test_faire for one Kotlin test package under layout.

    Args:
        name: Bazel target name (typically ``<area>_unit_test``).
        test_package: Kotlin package for JUnit ``--select-package`` (e.g. ``com.faire.layout``).
        srcs: Test sources; defaults to ``*Test.kt`` in this package.
        deps_extra: Additional deps merged after shared layout unit-test deps.
        **kwargs: Additional args passed to kt_jvm_unit_test_faire (e.g. ``size``, ``timeout``).
    """
    _srcs = srcs if srcs != None else native.glob(["*Test.kt"])
    kt_jvm_unit_test_faire(
        name = name,
        srcs = _srcs,
        args = ["--select-package=" + test_package],
        associates = [
            "//layout/src/main/kotlin:layout",
            "//layout/src/main/kotlin/com/faire/layout/persistence",
        ],
        jvm_flags = [
            "--add-opens=java.base/java.lang=ALL-UNNAMED",
            "--add-opens=java.base/java.util=ALL-UNNAMED",
        ],
        resource_strip_prefix = "layout/src/main/resources",
        resources = ["//layout/src/main/resources:layout_resources"],
        deps = _LAYOUT_UNIT_TEST_DEPS + deps_extra,
        **kwargs
    )
