"""Carts-specific test macros with carts-specific defaults.

Wraps kt_jvm_test_faire with carts-specific defaults.
Use these instead of kt_jvm_test_faire for carts tests.
"""

load("//bazel/test:kt_jvm_test_faire.bzl", "kt_jvm_component_test_faire", "kt_jvm_test_faire", "kt_jvm_unit_test_faire")

# Default associates for all carts integration tests.
_CARTS_INTEGRATION_DEFAULT_ASSOCIATES = [
    "//carts/src/integrationTest/kotlin/com/faire/carts:carts_integration_test_helpers",
    "//carts/src/main/kotlin:carts",
    "//carts/src/testFixtures/kotlin:carts",
]

# Default associates for carts unit and component tests.
_CARTS_DEFAULT_ASSOCIATES = [
    "//carts/src/main/kotlin:carts",
    "//carts/src/testFixtures/kotlin:carts",
]

def kt_jvm_test_carts_integration(
        name,
        package = None,
        auto_expand = True,
        exclude = [],
        associates = None,
        jvm_flags = None,
        resource_strip_prefix = "carts/src/main/resources",
        resources = None,
        runtime_deps = None,
        sidecars = None,
        size = "large",
        timeout = "long",
        flaky = True,
        misk_reuse_injector = True,
        misk_reuse_check = True,
        **kwargs):
    """Creates integration tests for carts with carts-specific defaults.

    Args:
        name: Target name
        package: Java/Kotlin package name (e.g., "com.faire.carts.actions"). Required when auto_expand=True.
        auto_expand: If True (default), creates one target per *Test.kt file. Set to False with explicit
                     srcs and --select-class args for files whose classes auto_expand cannot select.
        exclude: List of filenames to exclude
        associates: Additional associated libraries merged with carts defaults
        jvm_flags: Additional JVM flags merged with --add-opens default
        resource_strip_prefix: Resource strip prefix (default: "carts/src/main/resources")
        resources: Resources (default: carts_resources)
        runtime_deps: Runtime dependencies
        sidecars: Sidecars (default: ["cockroachdb_carts_or_h2"], the carts-only store with
                  carts_test pre-migrated, so the test runs on H2 when the pipeline sets
                  TEST_DISTRIBUTION_RUN_WITH_H2; pass ["cockroachdb_carts"] for tests that need
                  real CockroachDB, which also keeps TestCockroachDbModuleFactory off H2)
        size: Test size (default: "large")
        timeout: Test timeout (default: "long")
        flaky: If True (default), retries failed tests
        misk_reuse_injector: If True (default), reuses one injector across test methods for classes
                     whose `@MiskTestModule`s all extend `ReusableTestModule`
        misk_reuse_check: If True (default), fails any `@MiskTest` class whose `@MiskTestModule`s would
                     silently stop misk-test from reusing the injector
        **kwargs: Additional args passed to kt_jvm_test_faire (e.g., deps)
    """
    _associates = _CARTS_INTEGRATION_DEFAULT_ASSOCIATES + (associates if associates != None else [])
    _jvm_flags = ["--add-opens=java.base/java.lang=ALL-UNNAMED"] + (jvm_flags if jvm_flags != None else [])
    _resources = resources if resources != None else ["//carts/src/main/resources:carts_resources"]
    _sidecars = sidecars if sidecars != None else ["cockroachdb_carts_or_h2"]

    kt_jvm_test_faire(
        name = name,
        auto_expand = auto_expand,
        package = package,
        exclude = exclude,
        associates = _associates,
        flaky = flaky,
        jvm_flags = _jvm_flags,
        misk_reuse_injector = misk_reuse_injector,
        misk_reuse_check = misk_reuse_check,
        resource_strip_prefix = resource_strip_prefix,
        resources = _resources,
        runtime_deps = runtime_deps,
        sidecars = _sidecars,
        size = size,
        timeout = timeout,
        **kwargs
    )

def kt_jvm_test_carts_component(
        name,
        package,
        exclude = [],
        associates = None,
        flaky = True,
        **kwargs):
    """Creates auto-expanded component tests for carts with carts-specific defaults.

    Args:
        name: Target name
        package: Java/Kotlin package name (e.g., "com.faire.carts.producers")
        exclude: List of filenames to exclude
        associates: Additional associated libraries merged with carts defaults
        flaky: If True (default), retries failed tests
        **kwargs: Additional args passed to kt_jvm_component_test_faire (e.g., deps)
    """
    _associates = _CARTS_DEFAULT_ASSOCIATES + (associates if associates != None else [])

    kt_jvm_component_test_faire(
        name = name,
        auto_expand = True,
        package = package,
        exclude = exclude,
        associates = _associates,
        flaky = flaky,
        **kwargs
    )

def kt_jvm_test_carts(
        name,
        package,
        exclude = [],
        associates = None,
        flaky = True,
        **kwargs):
    """Creates tests for carts unit tests.

    Args:
        name: Target name
        package: Java/Kotlin package name (e.g., "com.faire.carts.producers")
        exclude: List of filenames to exclude
        associates: Additional associated libraries merged with carts defaults
        flaky: If True (default), retries failed tests
        **kwargs: Additional args passed to kt_jvm_unit_test_faire (e.g., deps, sidecars)
    """
    _associates = _CARTS_DEFAULT_ASSOCIATES + (associates if associates != None else [])

    kt_jvm_unit_test_faire(
        name = name,
        srcs = native.glob(["*.kt"], exclude = exclude),
        args = ["--select-package=" + package],
        associates = _associates,
        flaky = flaky,
        **kwargs
    )
