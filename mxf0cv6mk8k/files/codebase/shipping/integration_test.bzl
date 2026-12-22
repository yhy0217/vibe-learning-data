"""Shared macro for shipping integration tests: a MySQL target plus its CockroachDB twin."""

load("//bazel/test:kt_jvm_test_faire.bzl", "kt_jvm_test_faire")

_MAIN_ASSOCIATES = [
    ("shipping/shipping-migrating/shipping-migrating-persistence/", "//shipping/shipping-migrating/shipping-migrating-persistence/src/main/kotlin:shipping_migrating_persistence"),
    ("shipping/shipping-migrating/", "//shipping/shipping-migrating/src/main/kotlin:shipping_migrating"),
    ("shipping/src/", "//shipping/src/main/kotlin:shipping"),
]

_DEFAULT_RUNTIME_DEPS = [
    "//backend/backend-database/src/main/resources:migrations_lib",
    "//core/core-test-infrastructure/src/main/resources:core_test_infrastructure_resources_lib",
    "//shipping/src/main/resources:shipping_resources_lib",
]

_JVM_FLAGS = [
    "--add-opens=java.base/java.lang=ALL-UNNAMED",
    "--add-opens=java.base/java.util=ALL-UNNAMED",
]

def _package_from_path():
    path = native.package_name()
    marker = "/kotlin/"
    idx = path.find(marker)
    if idx < 0:
        fail("shipping_integration_test must be used under a src/<sourceSet>/kotlin/ directory, got '" + path + "'")
    return path[idx + len(marker):].replace("/", ".")

def _default_main_associate():
    path = native.package_name() + "/"
    for prefix, label in _MAIN_ASSOCIATES:
        if path.startswith(prefix):
            return label
    fail("shipping_integration_test has no default main associate for '" + native.package_name() + "'; pass main_associate")

def shipping_integration_test(
        name,
        deps,
        mysql = True,
        crdb = True,
        crdb_name = None,
        crdb_exclude = [],
        exclude = [],
        main_associate = None,
        associates = [],
        runtime_deps = [],
        timeout = "moderate",
        **kwargs):
    """Creates shipping integration tests for the current package.

    By default, every test runs against both MySQL and CockroachDB: one MySQL target and one
    CockroachDB twin. Pass ``crdb = False`` to create only the MySQL target, ``mysql = False`` to
    create only the CockroachDB twin (for packages whose tables exist only in CockroachDB), or
    ``crdb_exclude`` to keep specific files off the CockroachDB twin.

    The MySQL target runs one ``kt_jvm_test`` per ``*Test.kt`` (``auto_expand``). The CockroachDB
    twin runs every class in the package in one JVM with ``FAIRE_TEST_DB=CRDB``. Both targets opt
    into misk injector reuse across test methods (``misk_reuse_injector``).

    The twin is not ``auto_expand``: auto_expand's per-file target naming
    (auto_expand_tests.bzl's _to_group_target_name, use_group_names=False) is derived purely from
    the *Test.kt filename and ignores the macro's ``name``, so a CRDB-mode suffix would require
    changing that shared naming function for every auto_expand caller repo-wide.
    ``select_classes_from_srcs`` runs the same srcs under one combined JVM instead (loses
    auto_expand's per-class parallelism, gains zero shared-macro risk).

    Args:
        name: Name of the MySQL target.
        deps: Compile deps shared by both targets.
        mysql: Defaults to True, which creates the MySQL target. If False, only the CockroachDB
            twin is created.
        crdb: Defaults to True, which also creates the CockroachDB twin. If False, only the MySQL
            target is created.
        crdb_name: Name of the CockroachDB target; defaults to ``name + "_crdb"``.
        crdb_exclude: Files excluded from the CockroachDB target's ``glob(["**/*.kt"])``.
        exclude: ``*Test.kt`` files excluded from the MySQL target.
        main_associate: The library under test; defaults to the main library of the shipping
            project that contains this package.
        associates: Associates in addition to ``main_associate``.
        runtime_deps: Runtime deps in addition to the migration and shipping resource libraries.
        timeout: Bazel test timeout for both targets.
        **kwargs: Forwarded to both ``kt_jvm_test_faire`` targets.
    """
    main = main_associate if main_associate else _default_main_associate()
    common = dict(
        associates = [main] + [a for a in associates if a != main],
        deps = deps,
        jvm_flags = _JVM_FLAGS,
        misk_reuse_injector = True,
        runtime_deps = _DEFAULT_RUNTIME_DEPS + runtime_deps,
        timeout = timeout,
        **kwargs
    )

    if mysql:
        kt_jvm_test_faire(
            name = name,
            auto_expand = True,
            exclude = exclude,
            sidecars = ["mysql"],
            **common
        )

    if crdb:
        kt_jvm_test_faire(
            name = crdb_name if crdb_name else name + "_crdb",
            srcs = native.glob(["**/*.kt"], exclude = crdb_exclude),
            auto_expand = False,
            env = {"FAIRE_TEST_DB": "CRDB"},
            package = _package_from_path(),
            select_classes_from_srcs = True,
            sidecars = [
                "mysql",
                "cockroachdb",
            ],
            **common
        )

def shipping_crdb_integration_test(
        name,
        deps,
        srcs = None,
        exclude = [],
        main_associate = None,
        associates = [],
        runtime_deps = [],
        timeout = "moderate",
        **kwargs):
    """Creates CockroachDB-only shipping integration tests for the current package.

    Tests built with ``TestShippingCrdbAppModule`` run here instead of in ``shipping_integration_test``:
    one ``kt_jvm_test`` per ``*Test.kt`` (``auto_expand``), with no MySQL twin and no ``FAIRE_TEST_DB``.
    The ``mysql`` sidecar stays because the CockroachDB app module still installs the MySQL transactor
    infrastructure that ``TransactorRouterModule`` needs, without running MySQL migrations.

    Args:
        name: Name of the target.
        deps: Compile deps.
        srcs: ``*Test.kt`` files to run; defaults to every ``*Test.kt`` in the package.
        exclude: ``*Test.kt`` files excluded from the default glob. Ignored when ``srcs`` is set.
        main_associate: The library under test; defaults to the main library of the shipping
            project that contains this package.
        associates: Associates in addition to ``main_associate``.
        runtime_deps: Runtime deps in addition to the migration and shipping resource libraries.
        timeout: Bazel test timeout.
        **kwargs: Forwarded to ``kt_jvm_test_faire``.
    """
    main = main_associate if main_associate else _default_main_associate()
    kt_jvm_test_faire(
        name = name,
        srcs = srcs,
        exclude = exclude,
        auto_expand = True,
        associates = [main] + [a for a in associates if a != main],
        deps = deps,
        jvm_flags = _JVM_FLAGS,
        misk_reuse_injector = True,
        runtime_deps = _DEFAULT_RUNTIME_DEPS + runtime_deps,
        sidecars = [
            "mysql",
            "cockroachdb",
        ],
        timeout = timeout,
        **kwargs
    )
