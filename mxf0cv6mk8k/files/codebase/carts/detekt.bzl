"""Carts Detekt wiring built on shared ``//bazel/detekt:detekt_macros.bzl`` macros.

Modeled after ``inference/bazel/detekt.bzl`` and ``release-tool/bazel/defs.bzl``:

  * ``carts_detekt_test`` auto-injects the carts main + testFixtures friend paths when they
    are on the package's Detekt classpath, so each test ``BUILD.bazel`` only has to spell
    out the per-package classpath additions.
  * Per-source-set classpath constants (``CARTS_DETEKT_DEFAULT_TEST_CLASSPATH`` etc.)
    centralize the libraries common to most carts test packages so callers add only the
    package-specific extras to ``classpath_targets``.
"""

load("//bazel/detekt:detekt_macros.bzl", "detekt_main", "detekt_test")
load("//bazel/detekt:faire_detekt_service.bzl", "faire_detekt_service_default_main_sources_jar")

# Stable carts module labels for Detekt wiring.
CARTS_MAIN_KT_JVM_LIBRARY = "//carts/src/main/kotlin:carts"
CARTS_TEST_FIXTURES_LIBRARY = "//carts/src/testFixtures/kotlin:carts"
CARTS_INTEGRATION_TEST_HELPERS_LIBRARY = "//carts/src/integrationTest/kotlin/com/faire/carts:carts_integration_test_helpers"
CARTS_COMPONENT_TEST_FIXTURES_LIBRARY = "//carts/src/componentTest/kotlin/com/faire/carts:carts_component_test_fixtures"

# Classpath shared by most carts test/component/integration packages. Putting the main
# and testFixtures compiled JARs here gives Detekt TR the carts bytecode it needs for
# type resolution (the carts test sources consume the main API).
CARTS_DETEKT_DEFAULT_TEST_CLASSPATH = [
    CARTS_MAIN_KT_JVM_LIBRARY,
    CARTS_TEST_FIXTURES_LIBRARY,
    "//core/core-test-infrastructure/src/main/kotlin:core_test_infrastructure",
    "@maven//:org_assertj_assertj_core",
    "@maven//:org_jetbrains_kotlin_kotlin_stdlib",
    "@maven//:org_junit_jupiter_junit_jupiter_api",
]

# componentTest packages additionally use Misk testing + MockK + jakarta.inject.
CARTS_DETEKT_COMPONENT_TEST_CLASSPATH = CARTS_DETEKT_DEFAULT_TEST_CLASSPATH + [
    CARTS_COMPONENT_TEST_FIXTURES_LIBRARY,
    "@maven//:com_squareup_misk_misk_testing",
    "@maven//:io_mockk_mockk_jvm",
    "@maven//:jakarta_inject_jakarta_inject_api",
]

# integrationTest packages additionally use Misk testing and the carts integration test
# helpers (TestCartsAppModule, TestSetupHelper, ...).
CARTS_DETEKT_INTEGRATION_TEST_CLASSPATH = CARTS_DETEKT_DEFAULT_TEST_CLASSPATH + [
    CARTS_INTEGRATION_TEST_HELPERS_LIBRARY,
    "@maven//:com_squareup_misk_misk_testing",
]

# Friend-path JARs supplied to Detekt TR for Kotlin ``internal`` visibility parity with
# the test sources' associates.
_CARTS_DETEKT_BASE_FRIEND_PATH_TARGETS = [
    CARTS_MAIN_KT_JVM_LIBRARY,
    CARTS_TEST_FIXTURES_LIBRARY,
]

def _dedupe_labels(labels):
    seen = {}
    out = []
    for label in labels:
        if label not in seen:
            seen[label] = True
            out.append(label)
    return out

def carts_detekt_main(
        main_kt_jvm_library,
        classpath_targets = None,
        extra_srcjars = []):
    """Detekt for carts main-style targets.

    Args:
      main_kt_jvm_library: Main ``kt_jvm_library`` label analyzed by detekt.
      classpath_targets: Optional TR classpath labels; defaults to main library.
      extra_srcjars: Optional generated source jars for TR.
    """
    if classpath_targets == None:
        classpath_targets = [main_kt_jvm_library]

    main_sources_jar = faire_detekt_service_default_main_sources_jar(main_kt_jvm_library)
    detekt_main(
        module_srcs = [],
        external_classpath_targets = classpath_targets,
        generated_srcjars = [main_sources_jar] + extra_srcjars,
        self_module_classpath_targets = [],
    )

def carts_detekt_test(
        srcs,
        classpath_targets = None,
        friend_path_targets = [],
        test_srcjars = [],
        testonly = True):
    """Detekt for carts test/integrationTest/componentTest packages (one target per package).

    The carts main + testFixtures friend-path labels are added when they are on
    ``classpath_targets``; callers only need to pass package-specific additions in
    ``friend_path_targets``.

    Args:
      srcs: Kotlin sources to analyze.
      classpath_targets: Detekt TR classpath; defaults to ``CARTS_DETEKT_DEFAULT_TEST_CLASSPATH``.
        Component tests should use ``CARTS_DETEKT_COMPONENT_TEST_CLASSPATH``; integration tests
        ``CARTS_DETEKT_INTEGRATION_TEST_CLASSPATH``.
      friend_path_targets: Optional additional friend-path labels for Kotlin internals
        (e.g. shared per-package helper libraries used as ``associates``).
      test_srcjars: Optional generated source jars for TR.
      testonly: Whether generated detekt targets are test-only.
    """
    if classpath_targets == None:
        classpath_targets = CARTS_DETEKT_DEFAULT_TEST_CLASSPATH

    base_friend_path_targets = [
        label
        for label in _CARTS_DETEKT_BASE_FRIEND_PATH_TARGETS
        if label in classpath_targets
    ]

    detekt_test(
        module_srcs = srcs,
        external_classpath_targets = classpath_targets,
        generated_srcjars = test_srcjars,
        friend_path_targets = _dedupe_labels(base_friend_path_targets + friend_path_targets),
        testonly = testonly,
    )
