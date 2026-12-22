package com.faire.catalogs.bulk_products

import com.faire.address.Country
import com.faire.address.GeoConstraints.EU_GEOCONSTRAINT
import com.faire.address.GeoConstraints.USA_GEOCONSTRAINT
import com.faire.brand.FakeInternalBulkImportExportEmailServiceApi
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.bulk_products.BulkProductsMigratingSharedSetting.BRAND_BULK_PRODUCTS_ASYNC_EXPORT_MAX_PARTITION_SIZE
import com.faire.catalogs.bulk_products.BulkProductsMigratingSharedSetting.BRAND_BULK_PRODUCTS_FILE_MAX_ROWS
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CAD_PRICE_RETAIL
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CAD_PRICE_WHOLESALE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CUSTOM_FIELD_1_CHARACTER_LIMIT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CUSTOM_FIELD_1_TYPE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CUSTOM_LEAD_TIME
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.EUR_PRICE_RETAIL
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.EUR_PRICE_WHOLESALE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.GBP_PRICE_RETAIL
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.GBP_PRICE_WHOLESALE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.OPTION_1_VALUE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_NAME_ENGLISH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_TOKEN
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.USD_PRICE_RETAIL
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.USD_PRICE_WHOLESALE
import com.faire.catalogs.bulk_products.endpoint.BrandBulkProductExportsAction
import com.faire.catalogs.bulk_products.entities.DbCatalogsBulkProductExportChunkTable
import com.faire.catalogs.bulk_products.file_stores.FakeBrandExportedCatalogFileStore
import com.faire.catalogs.bulk_products.file_stores.service.BrandExportedCatalogFileStore
import com.faire.catalogs.bulk_products.jobs.ExportCatalogChunkJob
import com.faire.catalogs.bulk_products.persistence.queries.BrandCatalogExportQueries.DISCONTINUED_PRODUCTS_STALENESS_PERIOD
import com.faire.catalogs.bulk_products.service.BulkProductsExportGenerator
import com.faire.catalogs.bulk_products.service.BulkUploaderLocalizedStrings
import com.faire.catalogs.bulk_products.service.CustomizationGroupColumns
import com.faire.catalogs.persistence.entities.DbProductLeadTime
import com.faire.catalogs.products.updateShopPreferences
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test.users.AbstractUserTester
import com.faire.catalogs.test.users.AdminUserTester
import com.faire.catalogs.test.users.MakerEditorUserTester
import com.faire.common.Token
import com.faire.common.TokenType.BATCH_OPERATION
import com.faire.common.TokenType.BRAND
import com.faire.common.fromJson
import com.faire.common.getTimestamp
import com.faire.common.mapToSet
import com.faire.common.test.ResettableFake
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.money.moneyOf
import com.faire.core.time.TestClock
import com.faire.core.vendor.amazon.s3.S3Client
import com.faire.email.proto.EmailData.LargeCatalogExport
import com.faire.email.proto.EmailData.LargeCatalogExport.ExportChunk
import com.faire.external.BatchOperationQueries
import com.faire.external.DbBatchOperationItem
import com.faire.jobqueue.TestJobPublisher
import com.faire.localization.LocaleKey
import com.faire.localization.StringTranslator
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.product.ProductBuilder
import com.faire.products.createProductRelativePosition
import com.faire.proto.currency.CurrencyUnit.EUR
import com.faire.proto.data.BulkProductExportRequest
import com.faire.proto.data.BulkProductExportRequest.ExportType
import com.faire.proto.data.BulkProductExportRequest.ExportType.SELECTED_PRODUCTS
import com.faire.proto.data.BulkProductExportResponse
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState.DRAFT
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.Product.LifecycleState.SOFT_DELETED
import com.faire.proto.data.Product.LifecycleState.UNPUBLISHED
import com.faire.proto.data.ProductCustomization
import com.faire.proto.data.ProductCustomizationAdditionalCharge
import com.faire.proto.data.ProductCustomizationTypeEnum.CustomizationType
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductVariation
import com.faire.proto.data.ShopPreferences
import com.faire.proto.product.BrandProductsFilterRequest
import com.faire.proto.rfc3339.Timestamp
import com.faire.settings.SettingsMutator
import com.faire.test.RunJobs
import com.faire.xlsx.readers.XlsxReader
import com.faire.xlsx.sheets.UnvalidatedSheet
import com.faire.xlsx.sheets.readSheet
import com.google.gson.Gson
import com.google.inject.Provider
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.inject.ReusableTestModule
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import misk.web.Response
import misk.web.ResponseBody
import okio.Buffer
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.net.HttpURLConnection.HTTP_ACCEPTED
import java.util.concurrent.TimeUnit

private const val EXPORTED_PRODUCT_COUNT = 7

private object ExportCatalogChunkJobTestModule : ReusableTestModule() {
    override fun configure() {
        install(
            Modules.override(TestCatalogsAppModule).with(
                object : KAbstractModule() {
                    override fun configure() {
                        bind<BrandExportedCatalogFileStore>().to<FakeBrandExportedCatalogFileStore>()
                        bindSet<ResettableFake> { to<FakeBrandExportedCatalogFileStore>() }
                    }
                },
            ),
        )
    }
}

@MiskTest(startService = true)
@TagProductArea(ProductArea.BULK_PRODUCT_EXPORT)
internal class ExportCatalogChunkJobTest {
    @MiskTestModule
    private val module = ExportCatalogChunkJobTestModule

    @Inject
    private lateinit var bulkProductsTestBrandUsers: BulkProductsTestBrandUsers

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var adminUserTesterFactory: AdminUserTester.Factory

    @Inject
    private lateinit var makerEditorUserTesterFactory: MakerEditorUserTester.Factory

    @Inject
    private lateinit var internalBulkImportExportEmailServiceApi: FakeInternalBulkImportExportEmailServiceApi

    @Inject
    private lateinit var bulkUploaderLocalizedStrings: BulkUploaderLocalizedStrings

    @Inject
    private lateinit var brandExportedCatalogFileStore: FakeBrandExportedCatalogFileStore

    @Inject
    private lateinit var testBulkProductSheetCreator: TestBulkProductSheetCreator

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var s3Client: S3Client

    @Inject
    private lateinit var xlsxReader: XlsxReader

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var gson: Gson

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var stringTranslator: StringTranslator

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var productLeadTimeFactory: DbProductLeadTime.Factory

    private lateinit var brand: BrandEvent
    private lateinit var brandUser: BrandUserTester
    private lateinit var products: List<Product>
    private lateinit var inactiveProduct: Product

    @BeforeEach
    fun setUp() {
        brandUser = bulkProductsTestBrandUsers.signUpActivatedBrandUser()
        brand = brandUser.brand

        val exportedProducts = listOf(
            "Basic Product" to DRAFT,
            "Jeans" to PUBLISHED,
            "Wool Jeans" to PUBLISHED,
            "Denim Jeans" to PUBLISHED,
            "Work Jeans" to PUBLISHED,
            "Fall Coat" to PUBLISHED,
            "Summer Shorts" to PUBLISHED,
        ).map { (name, lifecycleState) -> buildProduct(name, lifecycleState) }
        products = exportedProducts.sortedBy { it.name }
        inactiveProduct = buildProduct("Retired Jeans", UNPUBLISHED)
        buildProduct("Deleted Jeans", SOFT_DELETED)

        clock.setNow(DateTime(2021, 1, 1, 0, 0))
    }

    @Test
    @RunJobs
    fun `catalog is saved to multiple files`() {
        setAsyncExportThresholdAndPartitionSize(1)
        doExportAndAssertChunkContents(
            request = BulkProductExportRequest(),
            productChunks = products.map { listOf(it) },
        )
    }

    @Test
    @RunJobs
    fun `catalog is sorted by name`() {
        setAsyncExportThresholdAndPartitionSize(5)

        brandUser.updateShopPreferences(ShopPreferences(useCustomProductSort = true))
        for ((position, product) in products.reversed().withIndex()) {
            serviceEventFixture.createProductRelativePosition(
                productToken = product.token!!.toToken(),
                brandToken = brand.token,
                makerRelativePosition = position.toLong(),
            )
        }

        doExportAndAssertChunkContents(
            request = BulkProductExportRequest(),
            productChunks = listOf(products.take(5), products.drop(5)),
        )
    }

    @Test
    @RunJobs
    fun `draft filter`() {
        val draft1 = products.single { it.name == "Basic Product" && it.lifecycleState == DRAFT }
        val draft2 = buildProduct("Basic Product 2", DRAFT)
        setAsyncExportThresholdAndPartitionSize(1)
        doExportAndAssertChunkContents(
            request = BulkProductExportRequest(
                exportType = ExportType.FILTERED_PRODUCTS,
                productFilters = BrandProductsFilterRequest(state = BrandProductsFilterRequest.StateCategory.DRAFT),
            ),
            productChunks = listOf(listOf(draft1), listOf(draft2)),
        )
    }

    @Test
    @RunJobs
    fun `product tokens filter`() {
        setAsyncExportThresholdAndPartitionSize(1)
        val products = products.take(2) + inactiveProduct
        doExportAndAssertChunkContents(
            request = BulkProductExportRequest(productTokens = products.map { it.token!! }),
            productChunks = products.map { listOf(it) },
        )

        doExportAndAssertChunkContents(
            request = BulkProductExportRequest(exportType = SELECTED_PRODUCTS, productTokens = products.map { it.token!! }),
            productChunks = products.map { listOf(it) },
        )
    }

    @Test
    @RunJobs
    fun `product tokens filter - mixed options`() {
        setAsyncExportThresholdAndPartitionSize(1)
        productBuilderProvider.get()
            .setName("Sweater v2")
            .addOrderabilityProductOption(
                productVariants = listOf(ProductVariation("Size", "S")),
                orderabilityType = ProductOption.OrderabilityType.PREORDER,
                expectedShipDate = clock.currentDateTime(),
                expectedShipWindowDays = 10,
            )
            .addOrderabilityProductOption(
                productVariants = listOf(ProductVariation("Size", "M")),
                orderabilityType = ProductOption.OrderabilityType.PREORDER,
                expectedShipDate = clock.currentDateTime().plusDays(11 + DISCONTINUED_PRODUCTS_STALENESS_PERIOD),
                expectedShipWindowDays = 10,
            )
            .build(brand)

        assertThat(exportSweaterOptionValues()).containsExactlyInAnyOrder(
            mapOf(PRODUCT_NAME_ENGLISH to "Sweater v2", OPTION_1_VALUE to "S"),
            mapOf(PRODUCT_NAME_ENGLISH to "Sweater v2", OPTION_1_VALUE to "M"),
        )

        clock.advance(11L + DISCONTINUED_PRODUCTS_STALENESS_PERIOD, TimeUnit.DAYS)

        assertThat(exportSweaterOptionValues()).containsExactly(
            mapOf(PRODUCT_NAME_ENGLISH to "Sweater v2", OPTION_1_VALUE to "M"),
        )
    }

    @Test
    @RunJobs
    fun `correct email is sent when export is a success`() {
        setAsyncExportThresholdAndPartitionSize(1)
        val response = exportProducts(brandUser, BulkProductExportRequest())
        assertThat(response.statusCode).isEqualTo(HTTP_ACCEPTED)

        val (batchOperationToken, _) = getExportData(response)

        assertEmailWasSent(
            batchOperationToken = batchOperationToken,
            user = brandUser,
            expiresAt = clock.currentDateTime().plusDays(2).getTimestamp(),
            exportChunks = successfulExportChunks(batchOperationToken),
        )
    }

    @Test
    fun `correct email is sent when there is a delay in processing the different jobs`() {
        setAsyncExportThresholdAndPartitionSize(1)
        val response = exportProducts(brandUser, BulkProductExportRequest())
        assertThat(response.statusCode).isEqualTo(HTTP_ACCEPTED)

        assertThat(jobPublisher.publishedJobsCount<BrandCatalogPartitionJob>()).isEqualTo(1)
        jobPublisher.processJobsOfType<BrandCatalogPartitionJob>()

        assertThat(jobPublisher.publishedJobsCount<ExportCatalogChunkJob>()).isEqualTo(EXPORTED_PRODUCT_COUNT)

        jobPublisher.processJobsOfType<BrandCatalogPartitionJob>()
        assertThat(jobPublisher.publishedJobsCount<BrandCatalogPartitionJob>()).isEqualTo(1)
        assertThat(jobPublisher.publishedJobsCount<ExportCatalogChunkJob>()).isEqualTo(EXPORTED_PRODUCT_COUNT)

        jobPublisher.runJobs(true)

        val timeWhenFirstJobIsRun = clock.currentDateTime()
        val firstJobToRun = jobPublisher.publishedJobs<ExportCatalogChunkJob>()[2]
        jobPublisher.publish(firstJobToRun)

        clock.advance(2, TimeUnit.HOURS)
        val remainingJobs = jobPublisher.publishedJobs<ExportCatalogChunkJob>() - firstJobToRun
        jobPublisher.publishInBatch(remainingJobs)

        val (batchOperationToken, _) = getExportData(response)

        assertThat(TestErrorAppender.takeMessages())
            .allMatch { it.contains("CatalogsTaxonomyLoader.taxonomyTypeCache is triggering a reload") }
        assertEmailWasSent(
            batchOperationToken = batchOperationToken,
            user = brandUser,
            expiresAt = timeWhenFirstJobIsRun.plusDays(2).getTimestamp(),
            exportChunks = successfulExportChunks(batchOperationToken),
        )
    }

    @Test
    @RunJobs
    fun `email is sent to admin if admin initiated the export for the brand`() {
        setAsyncExportThresholdAndPartitionSize(1)
        val adminUser = adminUserTesterFactory.create()
        val response = adminUser.editingAsBrand(brand) { exportProducts(adminUser, BulkProductExportRequest()) }
        assertThat(response.statusCode).isEqualTo(HTTP_ACCEPTED)

        val (batchOperationToken, _) = getExportData(response)

        assertEmailWasSent(
            batchOperationToken = batchOperationToken,
            user = adminUser,
            expiresAt = clock.currentDateTime().plusDays(2).getTimestamp(),
            exportChunks = successfulExportChunks(batchOperationToken),
        )
    }

    @Test
    @RunJobs
    fun `email is sent to maker editor if maker editor initiated the export for the brand`() {
        setAsyncExportThresholdAndPartitionSize(1)

        val makerEditor = makerEditorUserTesterFactory.create()
        val response = makerEditor.editingAsBrand(brand) { exportProducts(makerEditor, BulkProductExportRequest()) }
        assertThat(response.statusCode).isEqualTo(HTTP_ACCEPTED)

        val (batchOperationToken, _) = getExportData(response)

        assertEmailWasSent(
            batchOperationToken = batchOperationToken,
            user = makerEditor,
            expiresAt = clock.currentDateTime().plusDays(2).getTimestamp(),
            exportChunks = successfulExportChunks(batchOperationToken),
        )
    }

    @Test
    fun `jobs are aborted early if one job fails`() {
        setAsyncExportThresholdAndPartitionSize(1)
        val response = exportProducts(brandUser, BulkProductExportRequest())
        assertThat(response.statusCode).isEqualTo(HTTP_ACCEPTED)

        assertThat(jobPublisher.publishedJobsCount<BrandCatalogPartitionJob>()).isEqualTo(1)
        jobPublisher.processJobsOfType<BrandCatalogPartitionJob>()

        assertThat(jobPublisher.publishedJobsCount<ExportCatalogChunkJob>()).isEqualTo(EXPORTED_PRODUCT_COUNT)
        val jobs = jobPublisher.publishedJobs<ExportCatalogChunkJob>().toMutableList()
        jobPublisher.runJobs(true)
        jobPublisher.publish(jobs.removeFirst())

        brandExportedCatalogFileStore.failNextUpload()
        jobPublisher.publish(jobs.removeFirst())

        val (batchOperationToken, exportData) = getExportData(response)
        val expectedSucceeded = listOf(true) + List(EXPORTED_PRODUCT_COUNT - 1) { false }
        assertThat(exportData.map { it.batchOperationItem.errorMessage == null }).containsExactlyElementsOf(expectedSucceeded)

        assertEmailWasSent(
            batchOperationToken = batchOperationToken,
            user = brandUser,
            expiresAt = null,
            exportChunks = successfulExportChunks(batchOperationToken).mapIndexed { index, chunk ->
                if (index == 0) chunk else chunk.copy(downloadUrl = null)
            },
        )

        jobPublisher.publishInBatch(jobs)
        assertThat(getExportData(response).second.map { it.batchOperationItem.errorMessage == null })
            .containsExactlyElementsOf(expectedSucceeded)

        assertThat(internalBulkImportExportEmailServiceApi.largeCatalogExportCompleteRequests).isEmpty()

        assertThat(TestErrorAppender.takeLastMessage()).contains("Could not upload 2021/01/01/$batchOperationToken/1")
    }

    @Test
    @RunJobs
    fun `async export includes the customization and lead time columns`() {
        setAsyncExportThresholdAndPartitionSize(1)
        val customizableProduct = productBuilderProvider.get()
            .setName("Engraved Mug")
            .setUnitMultiplier(1)
            .addProductCustomization(
                ProductCustomization(
                    additionalCharges = listOf(
                        ProductCustomizationAdditionalCharge(
                            geoConstraint = USA_GEOCONSTRAINT,
                            additionalCharge = moneyOf(2_00L, CurrencyUnit.USD),
                        ),
                    ),
                    instructions = "Initials",
                    fieldName = "Engraving",
                    retailerInputMaxChars = 12L,
                    minOrderQuantity = 1,
                    type = CustomizationType.TEXT,
                    active = true,
                ),
            )
            .build(brand)
        transactor.callPrimary { session ->
            productLeadTimeFactory.create(
                session = session,
                productToken = customizableProduct.token!!.toToken(),
                lowerBoundLeadTimeDays = 15L,
                upperBoundLeadTimeDays = 21L,
            )
        }

        val response = exportProducts(brandUser, BulkProductExportRequest())
        assertThat(response.statusCode).isEqualTo(HTTP_ACCEPTED)
        val documentId = getExportData(response).second.single { it.startingKey == "Engraved Mug" }.documentId

        val sheet = getProductsSheet(documentId)
        testBulkProductSheetCreator.ensureColumnsExistInOrder(
            sheet,
            listOf(CUSTOM_LEAD_TIME) + CustomizationGroupColumns.identifiersInSheetOrder,
        )
        assertThat(
            testBulkProductSheetCreator.projectColumnValues(
                sheet,
                CUSTOM_FIELD_1_TYPE,
                CUSTOM_FIELD_1_CHARACTER_LIMIT,
                CUSTOM_LEAD_TIME,
            ),
        ).containsExactly(
            mapOf(
                CUSTOM_FIELD_1_TYPE to "Text input",
                CUSTOM_FIELD_1_CHARACTER_LIMIT to "12",
                CUSTOM_LEAD_TIME to "15 - 21 days",
            ),
        )
    }

    @Test
    @RunJobs
    fun `async export template is specific to brand currency`() {
        setAsyncExportThresholdAndPartitionSize(1)

        val frenchBrandUser = bulkProductsTestBrandUsers.signUpActivatedBrandUser(LocaleKey.FRENCH) {
            setBasedIn(Country.FRA).setShopCurrency(EUR)
        }

        val usdPrice = ProductOption.Price(
            retailPrice = moneyOf(30_00L, CurrencyUnit.USD),
            wholesalePrice = moneyOf(15_00L, CurrencyUnit.USD),
            geoConstraint = USA_GEOCONSTRAINT,
        )
        val eurPrice = ProductOption.Price(
            retailPrice = moneyOf(24_00L, CurrencyUnit.EUR),
            wholesalePrice = moneyOf(12_00L, CurrencyUnit.EUR),
            geoConstraint = EU_GEOCONSTRAINT,
        )
        val options = listOf("S", "M", "L", "XL").map { size ->
            ProductOption(
                prices = listOf(usdPrice, eurPrice),
                variations = listOf(ProductVariation(name = "Size", value_ = size)),
            )
        }
        productBuilderProvider.get()
            .addProductOptions(*options.toTypedArray())
            .build(frenchBrandUser.brand)

        val response = exportProducts(
            user = frenchBrandUser,
            request = BulkProductExportRequest(),
            brandToken = frenchBrandUser.getBrandToken(),
        )
        assertThat(response.statusCode).isEqualTo(HTTP_ACCEPTED)
        val documentId = getExportData(response).second.single().documentId

        val productSheet = getProductsSheet(documentId, LocaleKey.FRENCH)
        val descriptionRowNumber = BulkProductsExportGenerator.REQUIRED_OPTIONAL_ROW_INDEX + 1
        val euPriceColumnDescriptions = testBulkProductSheetCreator.getRowValuesForColumns(
            productSheet = productSheet,
            rowNumber = descriptionRowNumber,
            columnIdentifiers = setOf(EUR_PRICE_WHOLESALE, EUR_PRICE_RETAIL),
        )
        val nonEUPriceColumnDescriptions = testBulkProductSheetCreator.getRowValuesForColumns(
            productSheet = productSheet,
            rowNumber = descriptionRowNumber,
            columnIdentifiers = setOf(
                USD_PRICE_WHOLESALE,
                USD_PRICE_RETAIL,
                CAD_PRICE_WHOLESALE,
                CAD_PRICE_RETAIL,
                GBP_PRICE_WHOLESALE,
                GBP_PRICE_RETAIL,
            ),
        )

        assertThat(euPriceColumnDescriptions).containsExactly(
            "xlsx_bulk_uploader.mandatory_subheader",
            "xlsx_bulk_uploader.mandatory_subheader",
        )
        assertThat(nonEUPriceColumnDescriptions.toSet())
            .containsExactly(stringTranslator.get(LocaleKey.FRENCH, "xlsx_bulk_uploader.optional_subheader"))
    }

    private fun buildProduct(name: String, lifecycleState: Product.LifecycleState): Product {
        val product = productBuilderProvider.get().setName(name).setLifecycleState(lifecycleState).build(brand)
        clock.advance(1, TimeUnit.MINUTES)
        return product
    }

    private fun exportProducts(
        user: AbstractUserTester,
        request: BulkProductExportRequest,
        brandToken: Token<BRAND> = brand.token,
    ): Response<ResponseBody> {
        return user.action<BrandBulkProductExportsAction>().exportBrandProducts(brandToken.id, request)
    }

    private fun exportSweaterOptionValues(): List<Map<ProductColumnIdentifier, String>> {
        val response = exportProducts(
            brandUser,
            BulkProductExportRequest(exportType = ExportType.DEFAULT_BULK_EXPORT_PRODUCTS),
        )
        val documentId = getExportData(response).second.single { it.startingKey == "Sweater v2" }.documentId
        return testBulkProductSheetCreator.projectColumnValues(
            getProductsSheet(documentId),
            PRODUCT_NAME_ENGLISH,
            OPTION_1_VALUE,
        )
    }

    private fun doExportAndAssertChunkContents(
        request: BulkProductExportRequest,
        productChunks: List<List<Product>>,
    ) {
        assertThat(productChunks.flatten().mapToSet { it.options.size })
            .withFailMessage("This helper function assumes each product has one option")
            .containsExactly(1)

        val response = exportProducts(brandUser, request)
        assertThat(response.statusCode).isEqualTo(HTTP_ACCEPTED)

        val (batchOperationToken, exportData) = getExportData(response)
        assertThat(exportData).hasSize(productChunks.size)
        assertThat(exportData.map { it.batchOperationItem.errorMessage }).containsOnlyNulls()

        for ((index, exportAndProducts) in exportData.zip(productChunks).withIndex()) {
            val (export, products) = exportAndProducts
            assertChunk(export, batchOperationToken, index, products)

            val sheet = getProductsSheet(export.documentId)
            testBulkProductSheetCreator.assertProductRowCount(sheet, products.count())
            assertSheetProducts(sheet, products)
        }
    }

    private fun assertChunk(
        export: ExportData,
        batchOperationToken: Token<BATCH_OPERATION>,
        chunkNumber: Int,
        products: List<Product>,
    ) {
        assertThat(export.startingKey).isEqualTo(products.first().name)
        assertThat(export.endingKey).isEqualTo(products.last().name)
        assertThat(export.chunkNumber).isEqualTo(chunkNumber)
        assertThat(export.documentId).isEqualTo("2021/01/01/$batchOperationToken/$chunkNumber")
        assertThat(export.batchOperationItem.completedAt).isEqualTo(clock.currentDateTime())
        assertThat(export.batchOperationItem.resultUrl?.toString()).isEqualTo(chunkDownloadUrl(batchOperationToken, chunkNumber))
        assertThat(export.batchOperationItem.itemToken).isEqualTo("$batchOperationToken::$chunkNumber")
    }

    private fun assertSheetProducts(sheet: UnvalidatedSheet, products: List<Product>) {
        val rowColumnValues = testBulkProductSheetCreator.projectColumnValues(sheet, PRODUCT_NAME_ENGLISH, PRODUCT_TOKEN)
        for ((product, columnValues) in products.zip(rowColumnValues)) {
            assertThat(columnValues).containsEntry(PRODUCT_NAME_ENGLISH, product.name)
            assertThat(columnValues).containsEntry(PRODUCT_TOKEN, product.token)
        }
    }

    private fun successfulExportChunks(batchOperationToken: Token<BATCH_OPERATION>): List<ExportChunk> {
        return products.mapIndexed { index, product ->
            ExportChunk(
                chunkNumber = index,
                startingKey = product.name,
                endingKey = product.name,
                downloadUrl = chunkDownloadUrl(batchOperationToken, index),
            )
        }
    }

    private fun chunkDownloadUrl(batchOperationToken: Token<BATCH_OPERATION>, chunkNumber: Int): String {
        return "https://www.faire.com/api/catalogs/brand/${brand.token}/bulk-products/export/$batchOperationToken/$chunkNumber"
    }

    private fun assertEmailWasSent(
        batchOperationToken: Token<BATCH_OPERATION>,
        user: AbstractUserTester,
        expiresAt: Timestamp?,
        exportChunks: List<ExportChunk>,
    ) {
        val request = internalBulkImportExportEmailServiceApi.largeCatalogExportCompleteRequests.single()
        internalBulkImportExportEmailServiceApi.largeCatalogExportCompleteRequests.clear()
        assertThat(request.emailData).isEqualTo(
            LargeCatalogExport(
                batchOperationToken = batchOperationToken.id,
                brandToken = brand.token.id,
                userToken = user.basicUser.token,
                chunks = exportChunks,
                expiresAt = expiresAt,
            ),
        )
    }

    private fun getExportData(exportResponse: Response<ResponseBody>): Pair<Token<BATCH_OPERATION>, List<ExportData>> {
        val body = Buffer()
        exportResponse.body.writeTo(body)
        val batchOperationToken = checkNotNull(
            gson.fromJson<BulkProductExportResponse>(body.readUtf8()).batchOperationToken,
        ).toToken<BATCH_OPERATION>()

        val data = transactor.callPrimaryReadOnly { session ->
            val batchOperationItemsByToken = BatchOperationQueries.findByToken(session, batchOperationToken).items
                .associateBy { it.itemToken }
            session.createYawnCriteria(DbCatalogsBulkProductExportChunkTable) { chunks ->
                addEq(chunks.batchOperationToken, batchOperationToken)
                orderAsc(chunks.chunkNumber)
            }.list().map { dbBulkProductExportChunk ->
                ExportData(
                    startingKey = dbBulkProductExportChunk.startingKey,
                    endingKey = dbBulkProductExportChunk.endingKey,
                    chunkNumber = dbBulkProductExportChunk.chunkNumber,
                    documentId = dbBulkProductExportChunk.documentId,
                    batchOperationItem = batchOperationItemsByToken
                        .getValue(dbBulkProductExportChunk.batchOperationItemToken),
                )
            }
        }
        return batchOperationToken to data
    }

    private fun getProductsSheet(documentId: String, localeKey: LocaleKey = LocaleKey.ENGLISH): UnvalidatedSheet {
        val inputStream = checkNotNull(s3Client.getInputStream(brandExportedCatalogFileStore.getBucketName(), documentId))
        return xlsxReader.readSheet(inputStream, bulkUploaderLocalizedStrings.getProducts(localeKey))
    }

    private fun setAsyncExportThresholdAndPartitionSize(n: Int) {
        settingsMutator.writeSingleValue(BRAND_BULK_PRODUCTS_FILE_MAX_ROWS, n.toLong())
        settingsMutator.writeSingleValue(BRAND_BULK_PRODUCTS_ASYNC_EXPORT_MAX_PARTITION_SIZE, n)
    }

    private data class ExportData(
        val startingKey: String,
        val endingKey: String,
        val chunkNumber: Int,
        val documentId: String,
        val batchOperationItem: DbBatchOperationItem,
    )
}
