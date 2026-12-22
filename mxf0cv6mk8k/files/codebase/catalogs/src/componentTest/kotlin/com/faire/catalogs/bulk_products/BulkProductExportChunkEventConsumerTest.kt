package com.faire.catalogs.bulk_products

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.bulk_products.entities.DbCatalogsBulkProductExportChunk
import com.faire.catalogs.bulk_products.queries.CatalogsBulkProductExportChunkQueries
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.USER
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.TestClock
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

private object BulkProductExportChunkEventConsumerTestModule : KAbstractModule() {
    override fun configure() {
        install(TestCatalogsAppModule)
    }
}

@MiskTest(startService = true)
@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class BulkProductExportChunkEventConsumerTest {
    @MiskTestModule
    private val module = BulkProductExportChunkEventConsumerTestModule

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Test
    fun `an event with a user token creates a single row`() {
        val brandToken = Token.generate<BRAND>()
        val userToken = Token.generate<USER>()
        val id = Id.generate<DbCatalogsBulkProductExportChunk>()
        val createdAtMillis = clock.currentDateTime().minusDays(2).withMillisOfSecond(0).millis

        val event = serviceEventFixture.createBulkProductExportChunk(
            id = id,
            brandToken = brandToken,
            userToken = userToken,
            startingKey = "B",
            endingKey = "Y",
            chunkNumber = 3,
            documentId = "doc-3",
            createdAtMillis = createdAtMillis,
        )

        transactor.callPrimaryReadOnly { session ->
            with(findChunk(session, id)) {
                assertThat(batchOperationToken).isEqualTo(event.batchOperationToken)
                assertThat(batchOperationItemToken).isEqualTo(event.batchOperationItemToken)
                assertThat(startingKey).isEqualTo(event.startingKey)
                assertThat(endingKey).isEqualTo(event.endingKey)
                assertThat(chunkNumber).isEqualTo(event.chunkNumber)
                assertThat(documentId).isEqualTo(event.documentId)
                assertThat(this.brandToken).isEqualTo(event.brandToken)
                assertThat(this.userToken).isEqualTo(event.userToken)
                assertThat(createdAt.millis).isEqualTo(createdAtMillis)
            }
        }
    }

    @Test
    fun `an event with userToken null creates a row whose userToken is null`() {
        val brandToken = Token.generate<BRAND>()
        val id = Id.generate<DbCatalogsBulkProductExportChunk>()

        serviceEventFixture.createBulkProductExportChunk(
            id = id,
            brandToken = brandToken,
            userToken = null,
        )

        transactor.callPrimaryReadOnly { session ->
            assertThat(findChunk(session, id).userToken).isNull()
        }
    }

    @Test
    fun `a redelivered event with a different documentId and chunkNumber leaves the stored row unchanged`() {
        val brandToken = Token.generate<BRAND>()
        val id = Id.generate<DbCatalogsBulkProductExportChunk>()

        val event = serviceEventFixture.createBulkProductExportChunk(
            id = id,
            brandToken = brandToken,
            chunkNumber = 1,
            documentId = "doc-1",
        )

        serviceEventFixture.updateBulkProductExportChunk(id) { existing ->
            existing.copy(chunkNumber = 2, documentId = "doc-2")
        }

        transactor.callPrimaryReadOnly { session ->
            val chunks = CatalogsBulkProductExportChunkQueries.findByBrandTokenCreatedAfter(
                session = session,
                brandToken = brandToken,
                createdAfter = DateTime(0),
            )
            assertThat(chunks).hasSize(1)

            with(findChunk(session, id)) {
                assertThat(chunkNumber).isEqualTo(event.chunkNumber)
                assertThat(documentId).isEqualTo(event.documentId)
            }
        }
    }

    @Test
    fun `a batch with several distinct chunks inserts all of them`() {
        val brandToken = Token.generate<BRAND>()
        val ids = (0 until 3).map { Id.generate<DbCatalogsBulkProductExportChunk>() }

        serviceEventFixture.createBulkProductExportChunksBatch(
            ids = ids,
            brandToken = brandToken,
            eventModifiers = ids.indices.map { index ->
                { event: BulkProductExportChunkMigratingEvent ->
                    event.copy(chunkNumber = index, documentId = "doc-$index")
                }
            },
        )

        transactor.callPrimaryReadOnly { session ->
            val chunks = CatalogsBulkProductExportChunkQueries.findByIds(session, ids)
            assertThat(chunks.map { it.id }).containsExactlyInAnyOrderElementsOf(ids)
        }
    }

    private fun findChunk(
        session: ReadSession,
        id: Id<DbCatalogsBulkProductExportChunk>,
    ): DbCatalogsBulkProductExportChunk {
        return CatalogsBulkProductExportChunkQueries.findByIdOrNull(session, id)!!
    }
}
