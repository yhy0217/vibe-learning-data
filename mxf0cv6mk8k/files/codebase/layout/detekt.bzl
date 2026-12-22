"""Layout Detekt wiring built on shared ``//bazel/detekt:detekt_macros.bzl`` macros."""

load("//bazel/detekt:detekt_macros.bzl", "detekt_main", "detekt_test")
load("//bazel/detekt:faire_detekt_service.bzl", "faire_detekt_service_default_main_sources_jar")

LAYOUT_DETEKT_DEFAULT_TEST_CLASSPATH = [
    "//core/core-test-infrastructure/src/main/kotlin:core_test_infrastructure",
    "@maven//:org_assertj_assertj_core",
    "@maven//:org_junit_jupiter_junit_jupiter_api",
]

def layout_detekt_main(
        main_kt_jvm_library,
        classpath_targets = None,
        extra_srcjars = [],
        friend_path_targets = []):
    """Detekt for layout main-style targets.

    Args:
      main_kt_jvm_library: Main ``kt_jvm_library`` label analyzed by detekt.
      classpath_targets: Optional TR classpath labels; defaults to main library.
      extra_srcjars: Optional generated source jars for TR.
      friend_path_targets: Optional friend-path labels for Kotlin internals.
    """
    if classpath_targets == None:
        classpath_targets = [main_kt_jvm_library]
    main_sources_jar = faire_detekt_service_default_main_sources_jar(main_kt_jvm_library)
    detekt_main(
        module_srcs = [],
        external_classpath_targets = classpath_targets,
        friend_path_targets = friend_path_targets,
        generated_srcjars = [main_sources_jar] + extra_srcjars,
        self_module_classpath_targets = [],
    )

def layout_detekt_test(
        srcs,
        classpath_targets = None,
        friend_path_targets = [],
        test_srcjars = [],
        testonly = True):
    """Detekt for layout test-style targets.

    Args:
      srcs: Kotlin sources to analyze.
      classpath_targets: Optional TR classpath labels.
      friend_path_targets: Optional friend-path labels for Kotlin internals.
      test_srcjars: Optional generated source jars for TR.
      testonly: Whether generated detekt targets are test-only.
    """
    if classpath_targets == None:
        classpath_targets = LAYOUT_DETEKT_DEFAULT_TEST_CLASSPATH
    detekt_test(
        module_srcs = srcs,
        external_classpath_targets = classpath_targets,
        generated_srcjars = test_srcjars,
        friend_path_targets = friend_path_targets,
        testonly = testonly,
    )
