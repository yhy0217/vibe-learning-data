package com.faire.catalogs

import com.faire.persistence.TestCockroachDb

/**
 * Single source of truth for the catalogs test database name.
 *
 * Any catalogs component test that needs CockroachDB uses `TestDb.create()` as a
 * `@RegisterExtension` rather than wiring up Misk or Guice modules. The returned
 * [TestCockroachDb] provides [TestCockroachDb.withConnection] and
 * [TestCockroachDb.inTransaction] for direct JDBC and WriteSession access.
 */
object TestDb {
    fun create(): TestCockroachDb = TestCockroachDb(
        databaseName = "catalogs_test",
    )
}
