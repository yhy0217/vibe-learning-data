package com.faire.catalogs.persistence.translations

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.translations.entities.DbCatalogTranslatedString
import com.faire.catalogs.persistence.translations.entities.DbCatalogTranslatedStringTable
import com.faire.common.ThreadFactories
import com.faire.common.getOrRethrow
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.After
import org.junit.jupiter.api.Test
import java.util.concurrent.Executors

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class DbCatalogStringContentionTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var transactor: Transactor

    private val executorService = Executors.newFixedThreadPool(
        4,
        ThreadFactories.namedThreadFactory("DbCatalogStringContentionTest%d"),
    )

    @After
    fun tearDown() {
        executorService.shutdown()
    }

    @Test
    fun `sequential inserts appear to work`() {
        doInsert()
        doInsert()
        doInsert()
        transactor.callPrimaryReadOnly { session ->
            val strings = session.withoutIndexChecking { createYawnCriteria(DbCatalogTranslatedStringTable).list() }
            assertThat(strings).hasSize(1)
        }
    }

    @Test
    fun `concurrent inserts appear to work`() {
        val futures = (1..10).map { executorService.submit { doInsert() } }

        for (future in futures) {
            future.getOrRethrow()
        }

        transactor.callPrimaryReadOnly { session ->
            val strings = session.withoutIndexChecking { createYawnCriteria(DbCatalogTranslatedStringTable).list() }
            assertThat(strings).hasSize(1)
        }
    }

    private fun doInsert() {
        val ids = mutableSetOf<Id<DbCatalogTranslatedString>>()
        repeat(100) {
            transactor.callPrimary { session ->
                ids.add(DbCatalogTranslatedString.createOrGetForEntity(session, "Foo").id)
            }
        }

        assertThat(ids).hasSize(1)
    }
}
