"""Shared compile deps for //misk-core unit tests (Bazel)."""

MISK_CORE_UNIT_TEST_DEPS = [
    "//core/core-compression/src/main/kotlin:core_compression",
    "//protos/src/main/proto/faire/misk/core/test:com_faire_misk_core_test",
    "@maven//:app_cash_wisp_wisp_deployment_testing",
    "@maven//:com_squareup_okhttp3_okhttp_jvm",
    "@maven//:com_squareup_okio_okio_jvm",
    "@maven//:com_squareup_wire_wire_grpc_client_jvm",
    "@maven//:com_squareup_wire_wire_runtime_jvm",
    "@maven//:io_mockk_mockk_jvm",
    "@maven//:org_assertj_assertj_core",
    "@maven//:org_jetbrains_kotlin_kotlin_stdlib",
    "@maven//:org_junit_jupiter_junit_jupiter_api",
    "@maven//:org_junit_jupiter_junit_jupiter_params",
]
