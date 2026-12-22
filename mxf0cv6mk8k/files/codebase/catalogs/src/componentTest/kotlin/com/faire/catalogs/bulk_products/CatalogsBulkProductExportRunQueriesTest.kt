package com.faire.catalogs.bulk_products

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.bulk_products.entities.CatalogsBulkProductsEntitiesModule
import com.faire.catalogs.bulk_products.entities.DbCatalogsBulkProductExportRun
import com.faire.catalogs.bulk_products.queries.CatalogsBulkProductExportRunQueries
import com.faire.common.Token
import com.faire.common.TokenType.BATCH_OPERATION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.persistence.Transactor
import com.faire.proto.product.BrandProductFilter
import com.faire.proto.product.BrandProductsFilterRequest
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val SELECTED_PRODUCT_COUNT = 3
private const val FILTER_QUERY = "holiday"
private const val FILTER_TAG_VALUE = "bpt_holiday"

private object CatalogsBulkProductExportRunQueriesTestModule : KAbstractModule() {
    override fun configure() {
        install(TestCatalogsAppModule)
        install(CatalogsBulkProductsEntitiesModule)
    }
}

@MiskTest(startService = true)
@TagProductArea(ProductArea.BULK_PRODUCT_EXPORT)
internal class CatalogsBulkProductExportRunQueriesTest {
    @MiskTestModule
    private val module = CatalogsBulkProductExportRunQueriesTestModule

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var exportRunFactory: DbCatalogsBulkProductExportRun.Factory

    private data class RecordedRun(
        val batchOperationToken: Token<BATCH_OPERATION>,
        val includeUnpublished: Boolean,
        val selectedProductCount: Int?,
        val productFilters: BrandProductsFilterRequest?,
    )

    @Test
    fun `finds only the requested batches' runs with the context they recorded`() {
        val productFilters = BrandProductsFilterRequest(
            query = FILTER_QUERY,
            state = BrandProductsFilterRequest.StateCategory.DRAFT,
            brandProductFilters = listOf(
                BrandProductFilter(
                    productViewColumn = BrandProductFilter.ProductViewColumn.BRAND_PRODUCT_TAG,
                    type = BrandProductFilter.Type.STRING,
                    comparator = BrandProductFilter.Comparator.EQUAL_TO,
                    stringValue = FILTER_TAG_VALUE,
                ),
            ),
        )
        val filteredRun = RecordedRun(
            batchOperationToken = Token.generate(),
            includeUnpublished = true,
            selectedProductCount = null,
            productFilters = productFilters,
        )
        val selectedRun = RecordedRun(
            batchOperationToken = Token.generate(),
            includeUnpublished = false,
            selectedProductCount = SELECTED_PRODUCT_COUNT,
            productFilters = null,
        )
        val unrequestedRun = selectedRun.copy(batchOperationToken = Token.generate())
        transactor.callPrimary { session ->
            for (run in listOf(filteredRun, selectedRun, unrequestedRun)) {
                exportRunFactory.create(
                    session = session,
                    batchOperationToken = run.batchOperationToken,
                    includeUnpublished = run.includeUnpublished,
                    selectedProductCount = run.selectedProductCount,
                    productFilters = run.productFilters,
                )
            }
        }

        val foundRuns = transactor.callReplicaReadOnly { session ->
            CatalogsBulkProductExportRunQueries.findByBatchOperationTokens(
                session,
                listOf(filteredRun.batchOperationToken, selectedRun.batchOperationToken, Token.generate()),
            ).map { dbRun ->
                RecordedRun(
                    batchOperationToken = dbRun.batchOperationToken,
                    includeUnpublished = dbRun.includeUnpublished,
                    selectedProductCount = dbRun.selectedProductCount,
                    productFilters = dbRun.productFilters(),
                )
            }
        }

        assertThat(foundRuns).containsExactlyInAnyOrder(filteredRun, selectedRun)
    }
}
