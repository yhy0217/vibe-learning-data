package com.faire.catalogs.post_transaction_work

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.TestCockroachDb
import java.sql.Connection

/**
 * [ConnectionScope] for component tests that talk to CockroachDB through a `TestDb.create()` extension, so
 * [PostTransactionWorkStoreTester] reads the same database the code under test writes to.
 */
@TagProductArea(ProductArea.COCKROACH_DB)
class TestDbConnectionScope(private val db: TestCockroachDb) : ConnectionScope {
    override fun <T> execute(block: (Connection) -> T): T = db.withConnection(block)
}
