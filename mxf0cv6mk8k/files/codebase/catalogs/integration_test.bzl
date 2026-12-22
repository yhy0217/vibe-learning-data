"""Shared macro for catalogs integration tests."""

load("//bazel/test:kt_jvm_test_faire.bzl", "kt_jvm_test_faire")

def catalogs_integration_test(name, misk_reuse_injector = True, **kwargs):
    """Creates a catalogs integration test with misk injector reuse on by default.

    `@MiskTest` classes whose `@MiskTestModule`s all extend `ReusableTestModule` (such as
    `TestCatalogsAppModule`) reuse one injector across test methods instead of rebuilding it
    per method. Classes with any other module build a fresh injector per method as before.

    Args:
        name: Name of the test target.
        misk_reuse_injector: Defaults to True. Pass False to build a fresh injector per
            method for every class in the target.
        **kwargs: Forwarded to ``kt_jvm_test_faire``.
    """
    kt_jvm_test_faire(
        name = name,
        misk_reuse_injector = misk_reuse_injector,
        **kwargs
    )
