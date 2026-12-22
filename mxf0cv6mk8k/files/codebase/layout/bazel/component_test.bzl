"""Shared macro for layout component tests (one Bazel package per Kotlin package)."""

load("//bazel/test:auto_expand_tests.bzl", "auto_expand_test_names")
load("//bazel/test:kt_jvm_test_faire.bzl", "kt_jvm_component_test_faire")
load("//layout/bazel:component_test_deps.bzl", "LAYOUT_COMPONENT_TEST_DEPS")
load("//layout/bazel:layout_test_auto_expand.bzl", "layout_expand_autogen_name", "layout_srcs_include_non_test_kotlin")

_LAYOUT_COMPONENT_DEFAULT_ASSOCIATES = [
    "//layout/src/componentTest/kotlin/com/faire/layout:layout_component_test_support",
    "//layout/src/main/kotlin:layout",
    "//layout/src/main/kotlin/com/faire/layout/persistence",
]

def layout_component_test_faire(
        name,
        test_package,
        srcs = None,
        deps_extra = [],
        associates_extra = [],
        **kwargs):
    """Creates layout component tests for one Kotlin package (search-style auto_expand when possible).

    Args:
        name: Stable Bazel target name for the ``test_suite`` over expanded shards.
        test_package: Kotlin package passed to JUnit discovery.
        srcs: Optional explicit Kotlin sources; default ``glob([\"*Test.kt\"])``.
        deps_extra: Additional deps merged after shared layout component-test deps.
        associates_extra: Additional associate labels merged after layout defaults.
        **kwargs: Forwarded to ``kt_jvm_component_test_faire`` (for example ``sidecars``, ``exclude``).
    """
    _exclude = kwargs.pop("exclude", [])
    _srcs = srcs if srcs != None else native.glob(["*Test.kt"], allow_empty = True)

    if layout_srcs_include_non_test_kotlin(_srcs):
        kt_jvm_component_test_faire(
            name = name,
            auto_expand = False,
            package = test_package,
            srcs = _srcs,
            associates = _LAYOUT_COMPONENT_DEFAULT_ASSOCIATES + associates_extra,
            deps = LAYOUT_COMPONENT_TEST_DEPS + deps_extra,
            exclude = _exclude,
            jvm_flags = [
                "--add-opens=java.base/java.lang=ALL-UNNAMED",
                "--add-opens=java.base/java.util=ALL-UNNAMED",
            ],
            **kwargs
        )
    else:
        kt_jvm_component_test_faire(
            name = layout_expand_autogen_name(name),
            auto_expand = True,
            package = test_package,
            srcs = _srcs,
            associates = _LAYOUT_COMPONENT_DEFAULT_ASSOCIATES + associates_extra,
            deps = LAYOUT_COMPONENT_TEST_DEPS + deps_extra,
            exclude = _exclude,
            jvm_flags = [
                "--add-opens=java.base/java.lang=ALL-UNNAMED",
                "--add-opens=java.base/java.util=ALL-UNNAMED",
            ],
            **kwargs
        )
        native.test_suite(
            name = name,
            tests = [":" + t for t in auto_expand_test_names(exclude = _exclude)],
        )
