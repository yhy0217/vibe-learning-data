package com.faire.shipping

/**
 * Which database backs a [TestShippingAppModule] injector. Defaults to [MYSQL] so every existing
 * test is unaffected; [CRDB] is opt-in via the `FAIRE_TEST_DB` env var, letting Bazel run the same
 * test sources against both databases without editing the test classes themselves.
 */
enum class TestDb {
    MYSQL,
    CRDB,
    ;

    companion object {
        fun fromEnv(): TestDb {
            val raw = System.getenv("FAIRE_TEST_DB") ?: return MYSQL
            return entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: MYSQL
        }
    }
}
