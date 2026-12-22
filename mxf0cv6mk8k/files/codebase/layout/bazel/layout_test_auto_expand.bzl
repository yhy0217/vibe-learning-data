"""Layout test helpers: compose auto-expanded shards like ``search`` does in BUILD files.

``kt_jvm_test_faire(..., auto_expand=True)`` does not register a target named ``name``; callers
that need a stable label (for ``test_suite`` aggregation) use a synthetic expand-root name plus
``native.test_suite`` + ``auto_expand_test_names`` (see ``search/.../search/BUILD.bazel``).
"""

def layout_srcs_include_non_test_kotlin(srcs):
    """Returns whether explicit ``srcs`` include Kotlin files that are not ``*Test.kt``.

    When true, callers stay on a single ``kt_jvm_test`` with ``--select-package`` so co-located
    helpers compile with tests. Otherwise packages use parallel ``auto_expand`` plus ``test_suite``.

    Args:
        srcs: Explicit ``srcs`` list from a BUILD macro, or None.

    Returns:
        True if ``srcs`` is not a list of only ``*Test.kt`` files.
    """
    if srcs == None:
        return False
    if type(srcs) != "list":
        return True
    for s in srcs:
        if type(s) == "string" and not s.endswith("Test.kt"):
            return True
    return False

# Suffix for the synthetic ``kt_jvm_test_faire`` name; must not collide with ``*_test`` targets
# derived from ``*Test.kt`` filenames in the same package.
_LAYOUT_EXPAND_ROOT_SUFFIX = "_expand_autogen_internal"

def layout_expand_autogen_name(stable_name):
    """Returns the synthetic ``kt_jvm_test_faire`` target name used as the auto_expand root.

    Args:
        stable_name: The user-visible ``test_suite`` name.

    Returns:
        The internal expand-root target name (must not collide with ``*_test`` from filenames).
    """
    return stable_name + _LAYOUT_EXPAND_ROOT_SUFFIX
