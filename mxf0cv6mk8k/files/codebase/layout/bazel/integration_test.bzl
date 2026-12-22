"""Shared macro for layout integration tests (one Bazel package per Kotlin package)."""

load("//bazel/test:auto_expand_tests.bzl", "auto_expand_test_names")
load("//bazel/test:kt_jvm_test_faire.bzl", "kt_jvm_test_faire")
load("//layout/bazel:integration_test_deps.bzl", "LAYOUT_INTEGRATION_TEST_DEPS")
load("//layout/bazel:layout_test_auto_expand.bzl", "layout_expand_autogen_name", "layout_srcs_include_non_test_kotlin")

# Kotlin-only helper packages (no JUnit tests) used across integration tests.
_LAYOUT_INTEGRATION_DEFAULT_ASSOCIATES = [
    "//layout/src/integrationTest/kotlin/com/faire/layout/browse/utility:layout_browse_utility_integration_helpers",
    "//layout/src/integrationTest/kotlin/com/faire/layout/categories:layout_categories_integration_helpers",
    "//layout/src/integrationTest/kotlin/com/faire/layout:layout_integration_setup",
    "//layout/src/integrationTest/kotlin/com/faire/layout/homepage:layout_homepage_integration_helpers",
    "//layout/src/integrationTest/kotlin/com/faire/layout/users:layout_users_integration_helpers",
    "//layout/src/main/kotlin:layout",
    "//layout/src/main/kotlin/com/faire/layout/persistence",
]

# Linked as an **associate** (not a dep) when ``link_layout_root=True`` so integration tests share a
# Kotlin module with ``layout_root_integration_common`` and can use its ``internal`` helpers
# (e.g. ``SimilarBrandsTestHelper``). ``layout_migrating_test_fixtures`` remains a compile/runtime dep
# of that library and is merged via the associate graph.
_LAYOUT_ROOT_INTEGRATION_COMMON = "//layout/src/integrationTest/kotlin/com/faire/layout:layout_root_integration_common"

# ViewLayout extensions used by many integration tests (Gradle: testFixtures(project(":layout"))).
_LAYOUT_INTEGRATION_TEST_FIXTURES = ["//layout/src/testFixtures/kotlin:layout"]

def layout_integration_test_faire(
        name,
        test_package,
        srcs = None,
        deps_extra = [],
        associates_extra = [],
        link_layout_root = True,
        **kwargs):
    """Creates layout integration tests for one Kotlin package under ``layout``.

    Default sources are ``glob([\"*Test.kt\"], allow_empty=True)`` in this directory only.
    For mixed helper + test directories, pass explicit ``srcs`` (e.g. ``glob([\"*.kt\"])``); if that
    glob includes non-``*Test.kt`` files, a single ``kt_jvm_test`` with ``--select-package`` is used
    (same compilation unit as before). Otherwise this follows the ``search`` pattern: one
    ``kt_jvm_test`` per ``*Test.kt`` (``auto_expand``) plus a ``test_suite`` named ``name`` over
    ``auto_expand_test_names``.

    Shared helper-only packages live under dedicated ``*_integration_helpers`` targets.

    Args:
        name: Stable Bazel target name for the ``test_suite`` over expanded shards.
        test_package: Kotlin package passed to JUnit discovery.
        srcs: Optional explicit Kotlin sources; default ``glob([\"*Test.kt\"])``.
        deps_extra: Additional deps merged after shared layout integration-test deps.
        associates_extra: Additional associate labels merged after layout defaults.
        link_layout_root: When True (default), associates ``layout_root_integration_common`` so tests
            see ``internal`` helpers from that library. Use False for the ``com.faire.layout`` package
            and pass that target in ``associates_extra`` instead (avoid duplicate associate+dep).
        **kwargs: Forwarded to ``kt_jvm_test_faire`` (for example ``plugins``, ``exclude``).
    """
    _exclude = kwargs.pop("exclude", [])
    if srcs == None:
        srcs = native.glob(["*Test.kt"], allow_empty = True)
    _associates = _LAYOUT_INTEGRATION_DEFAULT_ASSOCIATES + associates_extra
    _deps = LAYOUT_INTEGRATION_TEST_DEPS + _LAYOUT_INTEGRATION_TEST_FIXTURES + deps_extra
    if link_layout_root:
        _associates = _associates + [_LAYOUT_ROOT_INTEGRATION_COMMON]

    if layout_srcs_include_non_test_kotlin(srcs):
        kt_jvm_test_faire(
            name = name,
            auto_expand = False,
            package = test_package,
            srcs = srcs,
            associates = _associates,
            deps = _deps,
            misk_reuse_injector = True,
            exclude = _exclude,
            jvm_flags = [
                "--add-opens=java.base/java.lang=ALL-UNNAMED",
                "--add-opens=java.base/java.util=ALL-UNNAMED",
            ],
            resource_strip_prefix = "layout/src/main/resources",
            resources = ["//layout/src/main/resources:layout_resources"],
            sidecars = ["cockroachdb"],
            size = "large",
            timeout = "long",
            **kwargs
        )
    else:
        kt_jvm_test_faire(
            name = layout_expand_autogen_name(name),
            auto_expand = True,
            package = test_package,
            srcs = srcs,
            associates = _associates,
            deps = _deps,
            misk_reuse_injector = True,
            exclude = _exclude,
            jvm_flags = [
                "--add-opens=java.base/java.lang=ALL-UNNAMED",
                "--add-opens=java.base/java.util=ALL-UNNAMED",
            ],
            resource_strip_prefix = "layout/src/main/resources",
            resources = ["//layout/src/main/resources:layout_resources"],
            sidecars = ["cockroachdb"],
            size = "large",
            timeout = "long",
            **kwargs
        )
        native.test_suite(
            name = name,
            tests = [":" + t for t in auto_expand_test_names(exclude = _exclude)],
        )
