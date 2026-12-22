package com.faire.catalogs.bulk_products

import com.faire.brand.createUser
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.bulk_products.BulkProductsMigratingSharedSetting.ENABLE_BULK_PRODUCT_EXPORT_RUNS_261204
import com.faire.catalogs.bulk_products.queries.CatalogsBulkProductExportRunQueries
import com.faire.catalogs.bulk_products.service.ExportProductFilters
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.Token
import com.faire.common.TokenType.BATCH_OPERATION
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.TestClock
import com.faire.external.BatchOperationQueries
import com.faire.external.DbBatchOperation
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.proto.product.BrandProductsFilterRequest
import com.faire.settings.SettingsMutator
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val PRODUCT_NAME = "Candle"

private object BrandCatalogPartitionJobHandlerTestModule : KAbstractModule() {
    override fun configure() {
        install(TestCatalogsAppModule)
    }
}

@MiskTest(startService = true)
@TagProductArea(ProductArea.BULK_PRODUCT_EXPORT)
internal class BrandCatalogPartitionJobHandlerTest {
    @MiskTestModule
    private val module = BrandCatalogPartitionJobHandlerTestModule

    @Inject
    private lateinit var handler: BrandCatalogPartitionJobHandler

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var batchOperationFactory: DbBatchOperation.Factory

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var clock: TestClock

    private lateinit var brand: BrandEvent

    private data class RecordedRun(
        val includeUnpublished: Boolean,
        val selectedProductCount: Int?,
        val productFilters: BrandProductsFilterRequest?,
    )

    @BeforeEach
    fun setUp() {
        brand = brandBuilderProvider.get().build()
    }

    @Test
    fun `records the filters and unpublished inclusion of a filtered export`() {
        seedProduct()
        val productFilters = BrandProductsFilterRequest(query = PRODUCT_NAME)

        val batchOperationToken = partition(exportFilters(productFilters = productFilters, includeUnpublished = true))

        assertThat(recordedRun(batchOperationToken)).isEqualTo(
            RecordedRun(includeUnpublished = true, selectedProductCount = null, productFilters = productFilters),
        )
    }

    @Test
    fun `records how many products a selected export contained`() {
        val productToken = seedProduct()

        val batchOperationToken = partition(exportFilters(productTokens = listOf(productToken), includeUnpublished = true))

        assertThat(recordedRun(batchOperationToken)).isEqualTo(
            RecordedRun(includeUnpublished = true, selectedProductCount = 1, productFilters = null),
        )
    }

    @Test
    fun `records an export without an unpublished flag as published only, as the export runs it`() {
        seedProduct()

        val batchOperationToken = partition(exportFilters(includeUnpublished = null))

        assertThat(recordedRun(batchOperationToken)).isEqualTo(
            RecordedRun(includeUnpublished = false, selectedProductCount = null, productFilters = null),
        )
    }

    @Test
    fun `records nothing when the setting is off but still partitions the export`() {
        seedProduct()
        settingsMutator.writeSingleValue(ENABLE_BULK_PRODUCT_EXPORT_RUNS_261204, false)

        val batchOperationToken = partition(exportFilters(includeUnpublished = true))

        assertThat(recordedRun(batchOperationToken)).isNull()
        assertThat(partitionCount(batchOperationToken)).isEqualTo(1)
    }

    @Test
    fun `records nothing for an export with no products to partition`() {
        val batchOperationToken = partition(exportFilters(includeUnpublished = true))

        assertThat(recordedRun(batchOperationToken)).isNull()
        assertThat(partitionCount(batchOperationToken)).isEqualTo(0)
    }

    private fun seedProduct(): Token<PRODUCT> {
        return productBuilderProvider.get().setName(PRODUCT_NAME).build(brand).token!!.toToken()
    }

    private fun exportFilters(
        productTokens: List<Token<PRODUCT>>? = null,
        productFilters: BrandProductsFilterRequest? = null,
        includeUnpublished: Boolean?,
    ): ExportProductFilters = ExportProductFilters(
        brandToken = brand.token,
        currentTimeInMillis = clock.currentTimeMillis(),
        productTokens = productTokens,
        productFilters = productFilters,
        includeUnpublished = includeUnpublished,
    )

    private fun partition(exportFilters: ExportProductFilters): Token<BATCH_OPERATION> {
        val userToken = serviceEventFixture.createUser().token
        val batchOperationToken = transactor.callPrimary { session ->
            batchOperationFactory.create(session, userToken).token
        }
        handler.handle(
            BrandCatalogPartitionJob(
                exportFilters = exportFilters,
                brandToken = brand.token,
                batchOperationToken = batchOperationToken,
            ),
        )
        return batchOperationToken
    }

    private fun recordedRun(batchOperationToken: Token<BATCH_OPERATION>): RecordedRun? {
        return transactor.callReplicaReadOnly { session ->
            CatalogsBulkProductExportRunQueries.findByBatchOperationTokens(session, listOf(batchOperationToken))
                .singleOrNull()
                ?.let { dbRun ->
                    RecordedRun(
                        includeUnpublished = dbRun.includeUnpublished,
                        selectedProductCount = dbRun.selectedProductCount,
                        productFilters = dbRun.productFilters(),
                    )
                }
        }
    }

    private fun partitionCount(batchOperationToken: Token<BATCH_OPERATION>): Int {
        return transactor.callReplicaReadOnly { session ->
            BatchOperationQueries.findByToken(session, batchOperationToken).items.size
        }
    }
}
