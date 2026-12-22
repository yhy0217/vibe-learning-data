package com.faire.catalogs.bulk_products

import com.faire.brand.shop_preferences.ShopPreferencesFetcher
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.bulk_products.service.BrandBulkProductExportSizeChecker
import com.faire.catalogs.bulk_products.service.BulkProductsExportGenerator
import com.faire.catalogs.bulk_products.service.ExportProductFilters
import com.faire.catalogs.bulk_products.service.FilteredProductExport
import com.faire.catalogs.bulk_products.service.ManuallySetBrandTokenForBulkUpload
import com.faire.catalogs.bulk_products.service.RealBrandBulkProductService
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.USER
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.TestClock
import com.faire.proto.data.ShopPreferences
import com.faire.proto.product.BrandProductFilter
import com.faire.proto.product.BrandProductFilter.ProductViewColumn
import com.faire.proto.product.BrandProductsFilterRequest
import com.faire.proto.products.fulfillment.ProductOptionFulfillmentStrategy
import com.faire.settings.Settings
import com.faire.xlsx.columns.filters.ExportColumnFilters
import com.faire.xlsx.sheets.WritableSheet
import io.mockk.every
import io.mockk.mockk
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private object RealBrandBulkProductServiceExportFiltersComponentTestModule : KAbstractModule() {
    override fun configure() {
        install(TestCatalogsAppModule)
    }
}

@MiskTest(startService = true)
@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class RealBrandBulkProductServiceExportFiltersComponentTest {

    @MiskTestModule
    private val module = RealBrandBulkProductServiceExportFiltersComponentTestModule

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var settings: Settings

    private val bulkProductsExportGenerator: BulkProductsExportGenerator = mockk(relaxed = true)
    private val exportSizeChecker: BrandBulkProductExportSizeChecker = mockk(relaxed = true)
    private val shopPreferencesFetcher: ShopPreferencesFetcher = mockk(relaxed = true)
    private val actionScopedBrandToken: ActionScopedOptional<ManuallySetBrandTokenForBulkUpload> = mockk(relaxed = true)

    private val service by lazy {
        every { exportSizeChecker.isExportTooLarge(any()) } returns false
        every { shopPreferencesFetcher.get(any<Token<BRAND>>()) } returns ShopPreferences(useCustomProductSort = false)
        every { actionScopedBrandToken.getOrThrow() } returns ManuallySetBrandTokenForBulkUpload()
        RealBrandBulkProductService(
            bulkProductUploadPeteRecorder = mockk(relaxed = true),
            brandBulkProductExportSizeChecker = exportSizeChecker,
            sessionDataProvider = mockk(relaxed = true),
            bulkProductsExportGenerator = bulkProductsExportGenerator,
            bulkProductsValidationOnlyTemplateGenerator = mockk(relaxed = true),
            importRunFactory = mockk(relaxed = true),
            transactor = mockk(relaxed = true),
            batchOperationFactory = mockk(relaxed = true),
            jobPublisher = mockk(relaxed = true),
            wireAdapter = mockk(relaxed = true),
            clock = clock,
            brandBulkProductsFileStore = mockk(relaxed = true),
            brandBulkProductImageFileStore = mockk(relaxed = true),
            settings = settings,
            entityLevelBulkProductImportRunLogIteratorFactory = mockk(relaxed = true),
            shopPreferencesFetcher = shopPreferencesFetcher,
            brandExportedCatalogFileStore = mockk(relaxed = true),
            brandCatalogLocaleKeyProvider = mockk(relaxed = true),
            actionScopedManuallySetBrandTokenForBulkUpload = actionScopedBrandToken,
            documentClassifier = mockk(relaxed = true),
            internalUserIdentityClient = mockk(relaxed = true),
            internalDocumentClient = mockk(relaxed = true),
            internalBrandCatalogUpdateRequisitionClient = mockk(relaxed = true),
            bulkProductImportRunSubmitter = mockk(relaxed = true),
            photoUploadsSaver = mockk(relaxed = true),
        )
    }

    @Test
    fun `exportProducts drops FULFILLED_BY filters and keeps other filters`() {
        assertThat(exportedFilterColumns()).containsExactly(ProductViewColumn.SKU)
    }

    private fun exportedFilterColumns(): List<ProductViewColumn?> {
        val brandToken = Token.generate<BRAND>()
        val capturedFilters = mutableListOf<ExportProductFilters>()
        every {
            bulkProductsExportGenerator.generate(any(), any(), any(), any(), any())
        } answers { call ->
            capturedFilters.add(call.invocation.args[0] as ExportProductFilters)
            listOf<WritableSheet>()
        }

        service.exportProducts(
            brandToken = brandToken,
            userToken = Token.generate<USER>(),
            productExport = FilteredProductExport(
                productFilters = BrandProductsFilterRequest(
                    brandProductFilters = listOf(
                        BrandProductFilter(
                            productViewColumn = ProductViewColumn.FULFILLED_BY,
                            type = BrandProductFilter.Type.STRING,
                            comparator = BrandProductFilter.Comparator.EQUAL_TO,
                            stringValue = ProductOptionFulfillmentStrategy.FULFILLED_BY_FAIRE.name,
                        ),
                        BrandProductFilter(
                            productViewColumn = ProductViewColumn.SKU,
                            type = BrandProductFilter.Type.STRING,
                            comparator = BrandProductFilter.Comparator.EQUAL_TO,
                            stringValue = "SKU-1",
                        ),
                    ),
                ),
            ),
            columnFilters = ExportColumnFilters(taxonomyTypes = null, brandToken = brandToken),
        )

        return capturedFilters.single().productFilters?.brandProductFilters.orEmpty().map { it.productViewColumn }
    }
}
