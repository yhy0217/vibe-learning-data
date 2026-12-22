package com.faire.catalogs.bulk_products

import com.faire.api.isTooManyRequests
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.bulk_products.BulkProductsMigratingSharedSetting.LARGE_CATALOG_EXPORT_RATE_LIMIT_MINUTES
import com.faire.catalogs.bulk_products.collection_bulk_add_products.service.CollectionBulkAddProductsExportScheduler
import com.faire.catalogs.bulk_products.entities.DbCatalogsBulkProductExportChunk
import com.faire.catalogs.bulk_products.jobs.CollectionBulkAddProductsPartitionJob
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.USER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.TestClock
import com.faire.external.BatchOperationQueries
import com.faire.external.DbBatchOperation
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.settings.Settings
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

private object CollectionBulkAddProductsExportSchedulerTestModule : KAbstractModule() {
    override fun configure() {
        install(TestCatalogsAppModule)
    }
}

@MiskTest(startService = true)
@TagProductArea(ProductArea.CORE_COLLECTIONS)
internal class CollectionBulkAddProductsExportSchedulerTest {
    @MiskTestModule
    private val module = CollectionBulkAddProductsExportSchedulerTestModule

    @Inject
    private lateinit var scheduler: CollectionBulkAddProductsExportScheduler

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var batchOperationFactory: DbBatchOperation.Factory

    @Inject
    private lateinit var dbBulkProductExportChunkFactory: DbCatalogsBulkProductExportChunk.Factory

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var settings: Settings

    private val userToken = Token.generate<USER>()

    @Test
    fun `schedules a batch operation for the requester and publishes its partition job`() {
        val brandToken = brandBuilderProvider.get().build().token

        val batchOperationToken = scheduler.schedule(brandToken, userToken)

        val (batchOperationUserToken, itemCount) = transactor.callPrimaryReadOnly { session ->
            val dbBatchOperation = BatchOperationQueries.findByToken(session, batchOperationToken)
            dbBatchOperation.userToken to dbBatchOperation.items.size
        }
        assertThat(batchOperationUserToken).isEqualTo(userToken)
        assertThat(itemCount).isEqualTo(0)
        assertThat(jobPublisher.publishedJobs<CollectionBulkAddProductsPartitionJob>()).containsExactly(
            CollectionBulkAddProductsPartitionJob(brandToken = brandToken, batchOperationToken = batchOperationToken),
        )
    }

    @Test
    fun `refuses a second bulk add products export while one is in progress for the same user`() {
        val brandToken = buildBrandWithProduct()
        scheduleAndPartition(brandToken)

        assertThatThrownBy { scheduler.schedule(brandToken, userToken) }
            .isTooManyRequests("Another bulk add products export is in progress")
    }

    @Test
    fun `allows a new bulk add products export once the rate limit window has elapsed`() {
        val brandToken = buildBrandWithProduct()
        scheduleAndPartition(brandToken)
        clock.advance(settings.get(LARGE_CATALOG_EXPORT_RATE_LIMIT_MINUTES) + 1L, TimeUnit.MINUTES)

        scheduler.schedule(brandToken, userToken)

        assertThat(jobPublisher.publishedJobs<CollectionBulkAddProductsPartitionJob>()).hasSize(2)
    }

    @Test
    fun `is not blocked by a catalog export in progress for the same user`() {
        val brandToken = brandBuilderProvider.get().build().token
        seedInProgressCatalogExport(brandToken)

        scheduler.schedule(brandToken, userToken)

        assertThat(jobPublisher.publishedJobs<CollectionBulkAddProductsPartitionJob>()).hasSize(1)
    }

    private fun buildBrandWithProduct(): Token<BRAND> {
        val brand = brandBuilderProvider.get().build()
        productBuilderProvider.get().setName("Candle").setBrandCode("CANDLE-1").build(brand)
        return brand.token
    }

    private fun scheduleAndPartition(brandToken: Token<BRAND>) {
        scheduler.schedule(brandToken, userToken)
        jobPublisher.processJobsOfType<CollectionBulkAddProductsPartitionJob>()
    }

    private fun seedInProgressCatalogExport(brandToken: Token<BRAND>) {
        transactor.callPrimary { session ->
            val dbBatchOperation = batchOperationFactory.create(session, userToken)
            val itemToken = "${dbBatchOperation.token}::0"
            batchOperationFactory.addItem(session, dbBatchOperation, itemToken)
            dbBulkProductExportChunkFactory.create(
                session = session,
                batchOperationToken = dbBatchOperation.token,
                batchOperationItemToken = itemToken,
                brandToken = brandToken,
                userToken = userToken,
                startingKey = "A",
                endingKey = "Z",
                chunkNumber = 0,
                documentId = "doc-0",
            )
        }
    }
}
