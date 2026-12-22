package com.faire.catalogs.bulk_products

import com.faire.catalogs.bulk_products.service.BrandBulkProductService
import com.faire.catalogs.bulk_products.service.toWire
import com.faire.catalogs.persistence.entities.DbCatalogProduct.Companion.getProductsByTokens
import com.faire.catalogs.persistence.prepack.queries.ProductCollectionQueries
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BULK_PRODUCT_IMPORT_RUN
import com.faire.common.TokenType.PRODUCT
import com.faire.common.mapNotNullToSet
import com.faire.common.toToken
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.WireCache
import com.faire.persistence.Transactor
import com.faire.proto.data.BulkProductImportRunLog.EntityAction
import com.faire.proto.data.BulkProductImportRunLog.ImportStatus
import com.faire.proto.data.BulkProductImportRunLog.ImportStatus.ERROR_INVALID_ROW
import com.faire.proto.data.BulkProductImportRunLog.ImportStatus.ROW_SUCCESS
import com.faire.proto.data.BulkProductImportRunOverview
import com.faire.proto.data.EntityLevelBulkProductImportRunLog
import com.faire.proto.data.Product
import com.faire.proto.data.ProductCollection
import com.faire.proto.data.ProductOption
import com.faire.proto.data.RunLevelBulkProductImportRunLog
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.assertj.core.api.Assertions.assertThat

@Singleton
class BulkImportRunResults @Inject internal constructor(
    private val brandBulkProductService: BrandBulkProductService,
    private val testBulkProductSheetCreator: TestBulkProductSheetCreator,
    private val wireCache: WireCache,
    private val wireAdapter: WireAdapter,
    private val transactor: Transactor,
) {
    fun submit(
        brandUser: BrandUserTester,
        rows: List<Map<ProductColumnIdentifier, Any>>,
        imageNames: List<String> = listOf(),
    ): ImportRunResult {
        val runToken = testBulkProductSheetCreator.submitSheetWithProducts(brandUser, rows, imageNames)
        return load(brandUser.getBrandToken(), runToken)
    }

    fun submitSpreadsheet(brandUser: BrandUserTester, spreadsheet: ByteArray): ImportRunResult {
        val runToken = testBulkProductSheetCreator.submitSpreadsheet(brandUser, spreadsheet)
        return load(brandUser.getBrandToken(), runToken)
    }

    fun load(brandToken: Token<BRAND>, runToken: Token<BULK_PRODUCT_IMPORT_RUN>): ImportRunResult {
        val details = brandBulkProductService.getBulkProductImportRunDetails(brandToken, runToken)
        val entityLogs = testBulkProductSheetCreator.loadEntityLevelLogs(brandToken, runToken)
        val productTokens = entityLogs.mapNotNullToSet { it.productToken?.toToken<PRODUCT>() }
        val productsByName = wireCache.getProductsByTokens(productTokens).values
            .groupBy { checkNotNull(it.name) { "Imported product ${it.token} has no name" } }
            .mapValues { (name, products) ->
                check(products.size == 1) { "More than one imported product is named $name" }
                products.single()
            }
        return ImportRunResult(
            overview = checkNotNull(details.runOverview),
            runLogs = details.runLogs,
            entityLogs = entityLogs,
            productsByName = productsByName,
            prepacksByProductName = transactor.callReplicaReadOnly { session ->
                productsByName.mapValues { (_, product) ->
                    ProductCollectionQueries.findPublishedPrePacksByProductToken(session, product.token!!.toToken())
                        .map { wireAdapter.toWire(it) }
                }
            },
        )
    }
}

class ImportRunResult(
    val overview: BulkProductImportRunOverview,
    val runLogs: List<RunLevelBulkProductImportRunLog>,
    val entityLogs: List<EntityLevelBulkProductImportRunLog>,
    val productsByName: Map<String, Product>,
    val prepacksByProductName: Map<String, List<ProductCollection>>,
) {
    fun assertOverview(
        productsDraftCreatedCount: Long = 0L,
        productsCreatedCount: Long = 0L,
        productsUpdatedCount: Long = 0L,
        productsWithErrorsCount: Long = 0L,
        productsUnchangedCount: Long = 0L,
        productsDeletedCount: Long = 0L,
        productsWithWarningsCount: Long = 0L,
        fileIsInvalid: Boolean = false,
    ): ImportRunResult {
        if (overview.productsWithErrorsCount != 0L && productsWithErrorsCount == 0L) {
            throw AssertionError("Unexpected error logs: ${entityLogs.filter { it.status == ERROR_INVALID_ROW }}")
        }
        assertThat(
            overview.copy(
                productsWithQualityIssuesCount = null,
                liveOutcomeCounts = null,
                // Progress counts depend on how the sheet was chunked, not on the import outcome, so they're covered
                // by RealBrandBulkProductServiceProgressCountsComponentTest instead
                productsToProcessCount = null,
                productsProcessedCount = null,
            ),
        ).isEqualTo(
            BulkProductImportRunOverview(
                productsCreatedCount = productsCreatedCount,
                productsDraftCreatedCount = productsDraftCreatedCount,
                productsUpdatedCount = productsUpdatedCount,
                productsUnchangedCount = productsUnchangedCount,
                productsWithErrorsCount = productsWithErrorsCount,
                productsWithWarningsCount = productsWithWarningsCount,
                productsDeletedCount = productsDeletedCount,
                fileIsInvalid = fileIsInvalid,
            ),
        )
        return this
    }

    fun englishMessagesByProductName(status: ImportStatus = ERROR_INVALID_ROW): Map<String?, List<String?>> {
        return entityLogs
            .filter { it.status == status }
            .groupBy(keySelector = { it.productName }, valueTransform = { it.englishStatusMessage })
    }

    fun successActions(productName: String): List<EntityAction?> {
        return entityLogs.filter { it.productName == productName && it.status == ROW_SUCCESS }.map { it.action }
    }

    fun product(name: String): Product = productsByName.getValue(name)
}

fun ProductOption.variationMap(): Map<String?, String?> = variations.associate { it.name to it.value_ }
