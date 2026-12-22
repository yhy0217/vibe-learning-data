package com.faire.catalogs.bulk_products

import com.faire.brands.BrandEvent
import com.faire.catalogs.CatalogsCRUDApiHelper
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.bulk_products.endpoint.BrandBulkProductTemplatesAction
import com.faire.catalogs.bulk_products.entities.DbCatalogsBulkProductImportRunLog
import com.faire.catalogs.bulk_products.queries.CatalogsBulkProductImportRunQueries
import com.faire.catalogs.bulk_products.service.BrandBulkProductService
import com.faire.catalogs.bulk_products.service.BulkProductsExportGenerator.Companion.NUM_HEADERS
import com.faire.catalogs.bulk_products.service.EntityLevelBulkProductImportRunLogIterator
import com.faire.catalogs.bulk_products.settings.CatalogsBulkProductsSetting.ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008
import com.faire.catalogs.proto.ProductCreationSource
import com.faire.catalogs.proto.UpdateProductRequest
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.common.Token
import com.faire.common.TokenType.BULK_PRODUCT_IMPORT_RUN
import com.faire.common.TokenType.PRODUCT
import com.faire.common.mapToSet
import com.faire.common.toList
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.fieldmask.FieldMaskBuilder
import com.faire.persistence.Transactor
import com.faire.proto.data.BulkProductImportIssue
import com.faire.proto.data.BulkProductImportIssue.Code.CELL_INVALID_VALUE
import com.faire.proto.data.BulkProductImportRun
import com.faire.proto.data.BulkProductImportRunLog
import com.faire.proto.data.BulkProductImportRunLog.EntityAction.ENTITY_CREATED
import com.faire.proto.data.BulkProductImportRunLog.EntityAction.ENTITY_CREATED_DRAFT
import com.faire.proto.data.BulkProductImportRunLog.EntityAction.ENTITY_UPDATED
import com.faire.proto.data.EntityLevelBulkProductImportRunLog
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState.DRAFT
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.product.BrandProductUpdate
import com.faire.settings.SettingsMutator
import com.faire.taxonomy.DefaultTaxonomyTypeTestUtil
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import okio.Buffer
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val NO_PRODUCTS_IN_FILE_MESSAGE =
    "We couldn’t find any products in this file. Add your products to the Products tab of the Faire template, " +
        "then upload again."

@MiskTest(startService = true)
@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class EntityLevelBulkProductImportRunLogIteratorTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var bulkProductsTestBrandUsers: BulkProductsTestBrandUsers

    @Inject
    private lateinit var defaultTaxonomyTypeTestUtil: DefaultTaxonomyTypeTestUtil

    @Inject
    private lateinit var entityLevelBulkProductImportRunLogIteratorFactory: EntityLevelBulkProductImportRunLogIterator.Factory

    @Inject
    private lateinit var testBulkProductSheetCreator: TestBulkProductSheetCreator

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var catalogsCRUDApiHelper: CatalogsCRUDApiHelper

    @Inject
    private lateinit var brandBulkProductService: BrandBulkProductService

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var dbCatalogsBulkProductImportRunLogFactory: DbCatalogsBulkProductImportRunLog.Factory

    private lateinit var brand: BrandEvent
    private lateinit var brandUser: BrandUserTester

    @BeforeEach
    fun setup() {
        defaultTaxonomyTypeTestUtil.getOrCreateTaxonomyTypeByEnglishName("Blanket")
        brandUser = bulkProductsTestBrandUsers.signUpActivatedBrandUser()
        brand = brandUser.brand
    }

    @Test
    @RunJobs
    fun `page size 1`() {
        val (runToken, entityLevelLogs) = importSheetWithDefaultProducts()

        val iterator = entityLevelBulkProductImportRunLogIteratorFactory.create(
            brandToken = brand.token,
            bulkProductImportRunToken = runToken,
            pageSize = 1,
        )

        for (entityLevelLog in entityLevelLogs) {
            assertThat(iterator.hasNext()).isTrue()
            val currentPage = iterator.next()
            assertThat(currentPage.map { it.rowNumber }).containsExactly(entityLevelLog.rowNumber)
            assertThat(currentPage.map { it.productName }).containsExactly(entityLevelLog.productName)
            assertThat(currentPage.map { it.action }).containsExactly(entityLevelLog.action)
        }
        assertThat(iterator.hasNext()).isFalse()
        assertThat(iterator.next()).isEmpty()
    }

    @Test
    @RunJobs
    fun `partial last page`() {
        val (runToken, entityLevelLogs) = importSheetWithDefaultProducts()

        val iterator = entityLevelBulkProductImportRunLogIteratorFactory.create(
            brandToken = brand.token,
            bulkProductImportRunToken = runToken,
            pageSize = 2,
        )

        // first page has 2 options, second page only has 1
        for (entityLevelLog in entityLevelLogs.chunked(2)) {
            assertThat(iterator.hasNext()).isTrue()
            val currentPage = iterator.next()
            assertThat(currentPage.map { it.rowNumber }).containsExactlyElementsOf(entityLevelLog.map { it.rowNumber })
            assertThat(currentPage.map { it.productName }).containsExactlyElementsOf(entityLevelLog.map { it.productName })
            assertThat(currentPage.map { it.action }).containsExactlyElementsOf(entityLevelLog.map { it.action })
        }
        assertThat(iterator.hasNext()).isFalse()
        assertThat(iterator.next()).isEmpty()
    }

    @Test
    @RunJobs
    fun `row number has multiple logs`() {
        settingsMutator.writeSingleValue(ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008, false)
        val product1Values = mapOf(
            ProductColumnIdentifier.PRODUCT_NAME to "Product 1",
            ProductColumnIdentifier.STATUS_V2 to "Draft",
            ProductColumnIdentifier.PRODUCT_TYPE to "Blanket",
            ProductColumnIdentifier.PRODUCT_DESCRIPTION to "Some Description",
            ProductColumnIdentifier.OPTION_IMAGE to "red.jpg",
            ProductColumnIdentifier.USD_PRICE_WHOLESALE to 10,
            ProductColumnIdentifier.USD_PRICE_RETAIL to 19.99,
            ProductColumnIdentifier.OPTION_1_NAME to "Size",
            ProductColumnIdentifier.OPTION_1_VALUE to "S",
            ProductColumnIdentifier.CASE_QUANTITY to "Error",
            ProductColumnIdentifier.MINIMUM_ORDER_QUANTITY to "Error",
            ProductColumnIdentifier.OPTION_STATUS to "Error",
            ProductColumnIdentifier.MIN_ORDER_QUANTITY_TYPE to "Case Pack",
        )

        val runToken = testBulkProductSheetCreator.submitSheetWithProducts(brandUser, listOf(product1Values))

        val iterator = entityLevelBulkProductImportRunLogIteratorFactory.create(
            brandToken = brand.token,
            bulkProductImportRunToken = runToken,
            pageSize = 1,
        )

        val errorMessagesByColumn = mapOf(
            ProductColumnIdentifier.CASE_QUANTITY to
                "“Error” isn’t a number, so we can’t use it in Case Size. " +
                "Enter numbers only, without units or symbols.",
            ProductColumnIdentifier.MINIMUM_ORDER_QUANTITY to
                "“Error” isn’t a number, so we can’t use it in Minimum Order Quantity. " +
                "Enter numbers only, without units or symbols.",
            ProductColumnIdentifier.OPTION_STATUS to
                "“Error” isn’t one of the options for Option Status. " +
                "Choose a value from the dropdown, or copy one from the Data Options tab.",
        )

        val entityLogs = errorMessagesByColumn.map { (column, errorMessage) ->
            EntityLevelBulkProductImportRunLog(
                runToken = runToken.id,
                rowNumber = NUM_HEADERS + 1,
                productName = "Product 1",
                status = BulkProductImportRunLog.ImportStatus.ERROR_INVALID_ROW,
                statusMessage = errorMessage,
                englishStatusMessage = errorMessage,
                issues = listOf(
                    BulkProductImportIssue(
                        code = CELL_INVALID_VALUE,
                        message = errorMessage,
                        englishMessage = errorMessage,
                        columnIdentifier = column.name,
                    ),
                ),
            )
        }

        assertThat(iterator.toList().map { it.single() }).containsExactlyInAnyOrderElementsOf(entityLogs)
    }

    @Test
    @RunJobs
    fun `no results`() {
        val template = Buffer()
        brandUser.action<BrandBulkProductTemplatesAction>().importTemplate(brand.token.id).body!!.writeTo(template)
        val runToken = testBulkProductSheetCreator.createImportRun(brandUser, template.readByteArray())

        testBulkProductSheetCreator.submitImportRun(brandUser, runToken)

        val runDetails = brandBulkProductService.getBulkProductImportRunDetails(brand.token, runToken)
        assertThat(runDetails.run!!.status).isEqualTo(BulkProductImportRun.ImportStatus.COMPLETE)
        assertThat(runDetails.runLogs.map { it.statusMessage })
            .containsExactly(NO_PRODUCTS_IN_FILE_MESSAGE)

        val iterator = entityLevelBulkProductImportRunLogIteratorFactory.create(
            brandToken = brand.token,
            bulkProductImportRunToken = runToken,
            pageSize = 2,
        )

        // No EntityLevelLogs because the file was invalid
        assertThat(iterator.hasNext()).isFalse()
        assertThat(iterator.next()).isEmpty()
    }

    @Test
    @RunJobs
    fun `overlays live catalog lifecycle when core improvements are enabled`() {
        settingsMutator.writeSingleValue(ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008, true)
        val (runToken, _) = importSheetWithDefaultProducts()

        val logs = testBulkProductSheetCreator.loadEntityLevelLogs(brand.token, runToken)

        assertThat(logs.mapToSet { it.action })
            .containsExactly(BulkProductImportRunLog.EntityAction.ENTITY_CREATED)
        assertThat(logs.mapToSet { it.productLifecycleState }).containsExactly(PUBLISHED)
        assertThat(logs.map { it.productToken }).allMatch { it != null }
    }

    @Test
    @RunJobs
    fun `does not overlay live catalog lifecycle when core improvements are disabled`() {
        settingsMutator.writeSingleValue(ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008, false)
        val (runToken, _) = importSheetWithDefaultProducts()

        val logs = testBulkProductSheetCreator.loadEntityLevelLogs(brand.token, runToken)

        assertThat(logs.mapToSet { it.action })
            .containsExactly(BulkProductImportRunLog.EntityAction.ENTITY_CREATED)
        assertThat(logs.map { it.productLifecycleState }).containsOnly(null)
    }

    @Test
    @RunJobs
    fun `overlays draft catalog lifecycle without rewriting the import action`() {
        settingsMutator.writeSingleValue(ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008, true)
        val runToken = importSheetWithDraftProduct()

        val logsAfterImport = testBulkProductSheetCreator.loadEntityLevelLogs(brand.token, runToken)
        assertThat(logsAfterImport.mapToSet { it.action })
            .containsExactly(BulkProductImportRunLog.EntityAction.ENTITY_CREATED_DRAFT)
        assertThat(logsAfterImport.mapToSet { it.productLifecycleState }).containsExactly(DRAFT)
        assertThat(logsAfterImport.mapToSet { it.productName }).containsExactly("Draft Cape")

        testBulkProductSheetCreator.withBrandScope(brand.token) {
            catalogsCRUDApiHelper.updateProduct(
                UpdateProductRequest(
                    product = BrandProductUpdate(
                        brandToken = brand.token.id,
                        token = logsAfterImport.map { it.productToken }.distinct().single(),
                        name = "Trident",
                        lifecycleState = PUBLISHED,
                        updateMask = FieldMaskBuilder<BrandProductUpdate>()
                            .add(BrandProductUpdate::name)
                            .add(BrandProductUpdate::lifecycleState)
                            .build(),
                    ),
                    source = ProductCreationSource(
                        createdWith = Product.CreatedWith.BRAND_PORTAL_MULTIPLE_PRODUCTS,
                    ),
                ),
            )
        }

        val logsAfterPublish = testBulkProductSheetCreator.loadEntityLevelLogs(brand.token, runToken)
        assertThat(logsAfterPublish.mapToSet { it.action })
            .containsExactly(BulkProductImportRunLog.EntityAction.ENTITY_CREATED_DRAFT)
        assertThat(logsAfterPublish.mapToSet { it.productLifecycleState }).containsExactly(PUBLISHED)
        assertThat(logsAfterPublish.mapToSet { it.productName }).containsExactly("Trident")
    }

    @Test
    @RunJobs
    fun `falls back to the created action for products missing from the product table`() {
        settingsMutator.writeSingleValue(ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008, true)
        val runToken = importSheetWithDraftProduct()
        val missingDraftToken = addLogForMissingProduct(runToken, rowOffset = 1, action = ENTITY_CREATED_DRAFT)
        val missingPublishedToken = addLogForMissingProduct(runToken, rowOffset = 2, action = ENTITY_CREATED)
        val missingUpdatedToken = addLogForMissingProduct(runToken, rowOffset = 3, action = ENTITY_UPDATED)

        val lifecycleStateByProductToken = testBulkProductSheetCreator.loadEntityLevelLogs(brand.token, runToken)
            .associate { it.productToken to it.productLifecycleState }

        assertThat(lifecycleStateByProductToken)
            .containsEntry(missingDraftToken, DRAFT)
            .containsEntry(missingPublishedToken, PUBLISHED)
            .containsEntry(missingUpdatedToken, null)
    }

    private fun addLogForMissingProduct(
        runToken: Token<BULK_PRODUCT_IMPORT_RUN>,
        rowOffset: Int,
        action: BulkProductImportRunLog.EntityAction,
    ): String {
        val missingProductToken = Token.generate<PRODUCT>().id
        transactor.callPrimary { session ->
            dbCatalogsBulkProductImportRunLogFactory.create(
                session = session,
                token = Token.generate(),
                bulkProductImportRun = CatalogsBulkProductImportRunQueries.findBulkProductImportRunByTokenFor(
                    session,
                    runToken,
                    brand.token,
                ),
                status = BulkProductImportRunLog.ImportStatus.ROW_SUCCESS,
                rowNumber = NUM_HEADERS + 1 + rowOffset,
                rootEntityAction = action,
                rootEntityToken = missingProductToken,
            )
        }
        return missingProductToken
    }

    private fun importSheetWithDefaultProducts(): Pair<Token<BULK_PRODUCT_IMPORT_RUN>, List<EntityLevelBulkProductImportRunLog>> {
        val productOption1Values = mapOf(
            ProductColumnIdentifier.PRODUCT_NAME to "Thor Cape",
            ProductColumnIdentifier.STATUS_V2 to "Published",
            ProductColumnIdentifier.PRODUCT_TYPE to "Blanket",
            ProductColumnIdentifier.PRODUCT_DESCRIPTION to "Some Description",
            ProductColumnIdentifier.PRODUCT_IMAGES to "red.jpg",
            ProductColumnIdentifier.USD_PRICE_WHOLESALE to 10,
            ProductColumnIdentifier.USD_PRICE_RETAIL to 19.99,
            ProductColumnIdentifier.OPTION_1_NAME to "Size",
            ProductColumnIdentifier.OPTION_1_VALUE to "S",
            ProductColumnIdentifier.CASE_QUANTITY to 6,
            ProductColumnIdentifier.MINIMUM_ORDER_QUANTITY to 18,
            ProductColumnIdentifier.MIN_ORDER_QUANTITY_TYPE to "Case Pack",
        )

        val productOption2Values = productOption1Values.toMutableMap().apply {
            putAll(
                mapOf(
                    ProductColumnIdentifier.PRODUCT_IMAGES to "black.jpg",
                    ProductColumnIdentifier.OPTION_1_VALUE to "M",
                ),
            )
        }

        val productOption3Values = productOption1Values.toMutableMap().apply {
            putAll(
                mapOf(
                    ProductColumnIdentifier.PRODUCT_IMAGES to "tree.jpg",
                    ProductColumnIdentifier.OPTION_1_VALUE to "L",
                ),
            )
        }

        val entityLogs = (0..2).map { rowNumberZeroIndexed ->
            EntityLevelBulkProductImportRunLog(
                rowNumber = NUM_HEADERS + 1 + rowNumberZeroIndexed,
                productName = "Thor Cape",
                action = BulkProductImportRunLog.EntityAction.ENTITY_CREATED,
            )
        }

        val runToken = testBulkProductSheetCreator.submitSheetWithProducts(
            brandUser,
            listOf(productOption1Values, productOption2Values, productOption3Values),
            listOf("red.jpg", "black.jpg", "tree.jpg"),
        )

        return Pair(runToken, entityLogs)
    }

    private fun importSheetWithDraftProduct(): Token<BULK_PRODUCT_IMPORT_RUN> {
        val productOptionValues = mapOf(
            ProductColumnIdentifier.PRODUCT_NAME to "Draft Cape",
            ProductColumnIdentifier.STATUS_V2 to "Draft",
            ProductColumnIdentifier.PRODUCT_TYPE to "Blanket",
            ProductColumnIdentifier.PRODUCT_DESCRIPTION to "Some Description",
            ProductColumnIdentifier.PRODUCT_IMAGES to "red.jpg",
            ProductColumnIdentifier.USD_PRICE_WHOLESALE to 10,
            ProductColumnIdentifier.USD_PRICE_RETAIL to 19.99,
            ProductColumnIdentifier.OPTION_1_NAME to "Size",
            ProductColumnIdentifier.OPTION_1_VALUE to "S",
            ProductColumnIdentifier.CASE_QUANTITY to 6,
            ProductColumnIdentifier.MINIMUM_ORDER_QUANTITY to 18,
            ProductColumnIdentifier.MIN_ORDER_QUANTITY_TYPE to "Case Pack",
        )

        return testBulkProductSheetCreator.submitSheetWithProducts(
            brandUser,
            listOf(productOptionValues),
            listOf("red.jpg"),
        )
    }
}
