package com.faire.catalogs.products
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test.users.AdminUserTester
import com.faire.catalogs.test_scenario.CatalogsBrandAndRetailerAndAdminTestScenario
import com.faire.common.DateTimes.PACIFIC_TIMEZONE
import com.faire.common.toToken
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.TRANSLATIONS
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.crm.campaigns.CoreBrandMarketingSetting.ENABLE_LOCALIZED_EMAIL_CAMPAIGN
import com.faire.product.ProductBuilder
import com.faire.product.assertLifecycleState
import com.faire.proto.data.CreateBrandProductTagRequest
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.ProductVariation
import com.faire.proto.data.RequestPaginationData
import com.faire.proto.languages.Language
import com.faire.proto.product.BrandProductFilter
import com.faire.proto.product.BrandProductFilter.ProductViewColumn.PRODUCT_TYPE
import com.faire.proto.product.BrandProductsFilterRequest
import com.faire.proto.product.GetBrandProductsRequest
import com.faire.proto.product.GetBrandProductsResponse.FilterOptions
import com.faire.proto.product.GetBrandProductsResponse.FilterOptions.FilterOptionValue
import com.faire.scenario.TestScenarioRunner
import com.faire.settings.SettingsMutator
import com.faire.taxonomy.ReplicatedTaxonomyTypeTestUtils
import com.faire.test.RunJobs
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class CatalogBrandProductsApiProductAttributeFilterTest {

    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var helperFactory: CatalogBrandProductsApiTestHelper.Factory

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var categoryTestUtils: ReplicatedTaxonomyTypeTestUtils

    @Inject
    private lateinit var testScenarioFactory: CatalogsBrandAndRetailerAndAdminTestScenario.Factory

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    private lateinit var brand: BrandEvent

    private lateinit var brandUser: BrandUserTester

    private lateinit var adminUserTester: AdminUserTester

    private lateinit var helper: CatalogBrandProductsApiTestHelper

    @BeforeEach
    fun setUp() {
        val testScenario = testScenarioRunner.setup(testScenarioFactory)
        brand = testScenario.brand
        brandUser = testScenario.brandUserTester
        adminUserTester = testScenario.adminUserTester

        categoryTestUtils.createTaxonomiesForTest()

        helper = helperFactory.create(brand, brandUser)
    }

    @Test
    @RunJobs(optInJobCategories = [TRANSLATIONS])
    fun `filter by product type`() {
        val draftJoggerProductTokens = (1..3).map {
            helper.createDraftProduct(taxonomyType = "Bird Bath", index = it).token
        }
        val activeDressProductTokens = (1..2).map {
            helper.createActiveProduct(taxonomyType = "Bath Caddy", index = it).token
        }
        val activeJoggerProductTokens = (1..2).map {
            helper.createActiveProduct(taxonomyType = "Bird Bath", index = it).token
        }
        // create 2 active products with no taxonomy type
        (1..2).map { helper.createActiveProduct(index = it).token }

        // get product type filter options from productViewColumnFilterOptions
        val productTypeFilterOptionValues = brandUser.getBrandProducts(
            GetBrandProductsRequest(
                paginationData = RequestPaginationData(pageNumber = 1),
                productFilters = BrandProductsFilterRequest(bulkEditorV2Enabled = true),
            ),
        )
            .productViewColumnFilterOptions.getValue(PRODUCT_TYPE.name)
            .filterOptionValues

        val dressTaxonomyTypeToken = productTypeFilterOptionValues.single { it.name == "Bath Caddy" }.token
        val joggerTaxonomyTypeToken = productTypeFilterOptionValues.single { it.name == "Bird Bath" }.token

        val request1 = GetBrandProductsRequest(
            productFilters = BrandProductsFilterRequest(
                brandProductFilters = listOf(
                    BrandProductFilter(
                        productViewColumn = PRODUCT_TYPE,
                        type = BrandProductFilter.Type.STRING,
                        comparator = BrandProductFilter.Comparator.EQUAL_TO,
                        stringValue = dressTaxonomyTypeToken,
                    ),
                ),
                bulkEditorV2Enabled = true,
            ),
        )
        with(brandUser.getBrandProducts(request1)) {
            assertThat(products.map { it.token }).containsExactlyInAnyOrderElementsOf(activeDressProductTokens)
            assertThat(totalResultsByState).assertTotalResultsCounts(active = 2)
            assertThat(productViewColumnFilterOptions).hasSize(1)
            assertThat(productViewColumnFilterOptions[PRODUCT_TYPE.name]).isEqualTo(
                FilterOptions(
                    listOf(
                        FilterOptionValue(dressTaxonomyTypeToken, "Bath Caddy"),
                    ),
                ),
            )
        }

        val request2 = GetBrandProductsRequest(
            productFilters = BrandProductsFilterRequest(
                brandProductFilters = listOf(
                    BrandProductFilter(
                        productViewColumn = PRODUCT_TYPE,
                        type = BrandProductFilter.Type.STRING,
                        comparator = BrandProductFilter.Comparator.EQUAL_TO,
                        stringValue = joggerTaxonomyTypeToken,
                    ),
                ),
                bulkEditorV2Enabled = true,
            ),
        )
        with(brandUser.getBrandProducts(request2)) {
            assertThat(products.map { it.token }).containsExactlyInAnyOrderElementsOf(
                draftJoggerProductTokens + activeJoggerProductTokens,
            )
            assertThat(totalResultsByState).assertTotalResultsCounts(draft = 3, active = 2)
            assertThat(productViewColumnFilterOptions).hasSize(1)
            assertThat(productViewColumnFilterOptions[PRODUCT_TYPE.name]).isEqualTo(
                FilterOptions(
                    listOf(
                        FilterOptionValue(joggerTaxonomyTypeToken, "Bird Bath"),
                    ),
                ),
            )
        }

        // search by taxonomy type "Bath Caddy" or "Bird Bath"
        // multi-select on product type filter is not supported on UI, but allowed in BE.
        val request3 = GetBrandProductsRequest(
            productFilters = BrandProductsFilterRequest(
                brandProductFilters = listOf(
                    BrandProductFilter(
                        productViewColumn = PRODUCT_TYPE,
                        type = BrandProductFilter.Type.STRING,
                        comparator = BrandProductFilter.Comparator.EQUAL_TO,
                        stringValue = dressTaxonomyTypeToken,
                    ),
                    BrandProductFilter(
                        productViewColumn = PRODUCT_TYPE,
                        type = BrandProductFilter.Type.STRING,
                        comparator = BrandProductFilter.Comparator.EQUAL_TO,
                        stringValue = joggerTaxonomyTypeToken,
                    ),
                ),
                bulkEditorV2Enabled = true,
            ),
        )
        with(brandUser.getBrandProducts(request3)) {
            assertThat(products.map { it.token }).containsExactlyInAnyOrderElementsOf(
                draftJoggerProductTokens + activeDressProductTokens + activeJoggerProductTokens,
            )
            assertThat(totalResultsByState).assertTotalResultsCounts(draft = 3, active = 4)
            assertThat(productViewColumnFilterOptions).hasSize(1)
            assertThat(productViewColumnFilterOptions[PRODUCT_TYPE.name]).isEqualTo(
                FilterOptions(
                    listOf(
                        FilterOptionValue(dressTaxonomyTypeToken, "Bath Caddy"),
                        FilterOptionValue(joggerTaxonomyTypeToken, "Bird Bath"),
                    ),
                ),
            )
        }

        // applying localized product type filters
        settingsMutator.writeSingleValue(ENABLE_LOCALIZED_EMAIL_CAMPAIGN, true)

        val deuRequest = GetBrandProductsRequest(
            overrideLanguage = Language.DEU,
            productFilters = BrandProductsFilterRequest(bulkEditorV2Enabled = true),
        )
        val deuProductTypeFilterOptionValues = brandUser.getBrandProducts(deuRequest)
            .productViewColumnFilterOptions.getValue(PRODUCT_TYPE.name)
            .filterOptionValues

        val deuDressTaxonomyTypeToken = deuProductTypeFilterOptionValues.single { it.name == "de:Bath Caddy" }.token
        val deuJoggerTaxonomyTypeToken = deuProductTypeFilterOptionValues.single { it.name == "de:Bird Bath" }.token

        val request4 = deuRequest.copy(
            productFilters = BrandProductsFilterRequest(
                brandProductFilters = listOf(
                    BrandProductFilter(
                        productViewColumn = PRODUCT_TYPE,
                        type = BrandProductFilter.Type.STRING,
                        comparator = BrandProductFilter.Comparator.EQUAL_TO,
                        stringValue = deuDressTaxonomyTypeToken,
                    ),
                ),
                bulkEditorV2Enabled = true,
            ),
        )
        with(brandUser.getBrandProducts(request4)) {
            assertThat(products.map { it.token }).containsExactlyInAnyOrderElementsOf(activeDressProductTokens)
            assertThat(totalResultsByState).assertTotalResultsCounts(active = 2)
            assertThat(productViewColumnFilterOptions).hasSize(1)
            assertThat(productViewColumnFilterOptions[PRODUCT_TYPE.name]).isEqualTo(
                FilterOptions(
                    listOf(
                        FilterOptionValue(deuDressTaxonomyTypeToken, "de:Bath Caddy"),
                    ),
                ),
            )
        }

        val request5 = deuRequest.copy(
            productFilters = BrandProductsFilterRequest(
                brandProductFilters = listOf(
                    BrandProductFilter(
                        productViewColumn = PRODUCT_TYPE,
                        type = BrandProductFilter.Type.STRING,
                        comparator = BrandProductFilter.Comparator.EQUAL_TO,
                        stringValue = deuJoggerTaxonomyTypeToken,
                    ),
                ),
                bulkEditorV2Enabled = true,
            ),
        )
        with(brandUser.getBrandProducts(request5)) {
            assertThat(products.map { it.token }).containsExactlyInAnyOrderElementsOf(
                draftJoggerProductTokens + activeJoggerProductTokens,
            )
            assertThat(totalResultsByState).assertTotalResultsCounts(draft = 3, active = 2)
            assertThat(productViewColumnFilterOptions).hasSize(1)
            assertThat(productViewColumnFilterOptions[PRODUCT_TYPE.name]).isEqualTo(
                FilterOptions(
                    listOf(
                        FilterOptionValue(deuJoggerTaxonomyTypeToken, "de:Bird Bath"),
                    ),
                ),
            )
        }

        // search by localized taxonomy type "de:Bath Caddy" or "de:Bird Bath"
        // multi-select on product type filter is not supported on UI, but allowed in BE.
        val request6 = deuRequest.copy(
            productFilters = BrandProductsFilterRequest(
                brandProductFilters = listOf(
                    BrandProductFilter(
                        productViewColumn = PRODUCT_TYPE,
                        type = BrandProductFilter.Type.STRING,
                        comparator = BrandProductFilter.Comparator.EQUAL_TO,
                        stringValue = deuDressTaxonomyTypeToken,
                    ),
                    BrandProductFilter(
                        productViewColumn = PRODUCT_TYPE,
                        type = BrandProductFilter.Type.STRING,
                        comparator = BrandProductFilter.Comparator.EQUAL_TO,
                        stringValue = deuJoggerTaxonomyTypeToken,
                    ),
                ),
                bulkEditorV2Enabled = true,
            ),
        )
        with(brandUser.getBrandProducts(request6)) {
            assertThat(products.map { it.token }).containsExactlyInAnyOrderElementsOf(
                draftJoggerProductTokens + activeDressProductTokens + activeJoggerProductTokens,
            )
            assertThat(totalResultsByState).assertTotalResultsCounts(draft = 3, active = 4)
            assertThat(productViewColumnFilterOptions).hasSize(1)
            assertThat(productViewColumnFilterOptions[PRODUCT_TYPE.name]).isEqualTo(
                FilterOptions(
                    listOf(
                        FilterOptionValue(deuDressTaxonomyTypeToken, "de:Bath Caddy"),
                        FilterOptionValue(deuJoggerTaxonomyTypeToken, "de:Bird Bath"),
                    ),
                ),
            )
        }
    }

    @Test
    fun `filter by preorderable`() {
        val draftProducts = (0..4).map { helper.createDraftProduct(preorderable = (it % 2 == 0), index = it) }
        val activeProducts = (0..3).map { helper.createActiveProduct(preorderable = (it % 3 == 0), index = it) }

        val request1 = GetBrandProductsRequest(
            productFilters = BrandProductsFilterRequest(
                brandProductFilters = listOf(
                    BrandProductFilter(
                        productViewColumn = BrandProductFilter.ProductViewColumn.PREORDERABLE,
                        type = BrandProductFilter.Type.BOOLEAN,
                        comparator = BrandProductFilter.Comparator.EQUAL_TO,
                        booleanValue = true,
                    ),
                ),
                bulkEditorV2Enabled = true,
            ),
        )
        with(brandUser.getBrandProducts(request1)) {
            assertThat(products.map { it.token }).containsExactlyInAnyOrder(
                draftProducts[0].token,
                draftProducts[2].token,
                draftProducts[4].token,
                activeProducts[0].token,
                activeProducts[3].token,
            )
            assertThat(totalResultsByState).assertTotalResultsCounts(draft = 3, active = 2)
        }

        val request2 = GetBrandProductsRequest(
            productFilters = BrandProductsFilterRequest(
                brandProductFilters = listOf(
                    BrandProductFilter(
                        productViewColumn = BrandProductFilter.ProductViewColumn.PREORDERABLE,
                        type = BrandProductFilter.Type.BOOLEAN,
                        comparator = BrandProductFilter.Comparator.EQUAL_TO,
                        booleanValue = false,
                    ),
                ),
                bulkEditorV2Enabled = true,
            ),
        )
        with(brandUser.getBrandProducts(request2)) {
            assertThat(products.map { it.token }).containsExactlyInAnyOrder(
                draftProducts[1].token,
                draftProducts[3].token,
                activeProducts[1].token,
                activeProducts[2].token,
            )
            assertThat(totalResultsByState).assertTotalResultsCounts(draft = 2, active = 2)
        }

        val request3 = GetBrandProductsRequest(
            productFilters = BrandProductsFilterRequest(
                state = BrandProductsFilterRequest.StateCategory.DRAFT,
                brandProductFilters = listOf(
                    BrandProductFilter(
                        productViewColumn = BrandProductFilter.ProductViewColumn.PREORDERABLE,
                        type = BrandProductFilter.Type.BOOLEAN,
                        comparator = BrandProductFilter.Comparator.EQUAL_TO,
                        booleanValue = true,
                    ),
                ),
                bulkEditorV2Enabled = true,
            ),
        )
        with(brandUser.getBrandProducts(request3)) {
            assertThat(products.map { it.token }).containsExactlyInAnyOrder(
                draftProducts[0].token,
                draftProducts[2].token,
                draftProducts[4].token,
            )
            assertThat(totalResultsByState).assertTotalResultsCounts(draft = 3, active = 2)
        }

        // test PREORDERABLE = true OR PREORDERABLE = false works
        val request4 = GetBrandProductsRequest(
            productFilters = BrandProductsFilterRequest(
                state = BrandProductsFilterRequest.StateCategory.DRAFT,
                brandProductFilters = listOf(
                    BrandProductFilter(
                        productViewColumn = BrandProductFilter.ProductViewColumn.PREORDERABLE,
                        type = BrandProductFilter.Type.BOOLEAN,
                        comparator = BrandProductFilter.Comparator.EQUAL_TO,
                        booleanValue = true,
                    ),
                    BrandProductFilter(
                        productViewColumn = BrandProductFilter.ProductViewColumn.PREORDERABLE,
                        type = BrandProductFilter.Type.BOOLEAN,
                        comparator = BrandProductFilter.Comparator.EQUAL_TO,
                        booleanValue = false,
                    ),
                ),
                bulkEditorV2Enabled = true,
            ),
        )
        with(brandUser.getBrandProducts(request4)) {
            assertThat(products.map { it.token }).containsExactlyInAnyOrderElementsOf(draftProducts.map { it.token })
            assertThat(totalResultsByState).assertTotalResultsCounts(draft = 5, active = 4)
        }

        // tests below show that BrandProductsFilterRequest.ProductType.PREORDER (old filter) &
        // BrandProductFilter.ProductViewColumn.PREORDERABLE (new filter) returns the same results
        with(
            brandUser.getBrandProducts(
                GetBrandProductsRequest(
                    productFilters = BrandProductsFilterRequest(
                        productTypeFilters = listOf(BrandProductsFilterRequest.ProductType.PREORDER),
                    ),
                ),
            ),
        ) {
            assertThat(products.map { it.token }).containsExactlyInAnyOrder(
                draftProducts[0].token,
                draftProducts[2].token,
                draftProducts[4].token,
                activeProducts[0].token,
                activeProducts[3].token,
            )
            assertThat(totalResultsByState).assertTotalResultsCounts(draft = 3, active = 2)
        }

        with(
            brandUser.getBrandProducts(
                GetBrandProductsRequest(
                    productFilters = BrandProductsFilterRequest(
                        state = BrandProductsFilterRequest.StateCategory.DRAFT,
                        productTypeFilters = listOf(BrandProductsFilterRequest.ProductType.PREORDER),
                    ),
                ),
            ),
        ) {
            assertThat(products.map { it.token }).containsExactlyInAnyOrder(
                draftProducts[0].token,
                draftProducts[2].token,
                draftProducts[4].token,
            )
            assertThat(totalResultsByState).assertTotalResultsCounts(draft = 3, active = 2)
        }
    }

    @Test
    fun `filter by product name`() {
        val draftProductTokens = (1..2).map { helper.createDraftProduct(index = it).token }
        val activeProductTokens = (1..3).map { helper.createActiveProduct(index = it).token }
        val inactiveProductTokens = (1..4).map { helper.createInactiveProduct().token }
        val backorderedProductTokens = (1..5).map { helper.createBackorderedProduct().token }

        val request1 = GetBrandProductsRequest(
            productFilters = BrandProductsFilterRequest(
                brandProductFilters = listOf(
                    BrandProductFilter(
                        productViewColumn = BrandProductFilter.ProductViewColumn.PRODUCT_NAME,
                        type = BrandProductFilter.Type.STRING,
                        comparator = BrandProductFilter.Comparator.EQUAL_TO,
                        stringValue = "Active 2",
                    ),
                ),
                bulkEditorV2Enabled = true,
            ),
        )
        with(brandUser.getBrandProducts(request1)) {
            assertThat(products.single().token).isEqualTo(activeProductTokens[1])
            assertThat(totalResultsByState).assertTotalResultsCounts(active = 1)
        }

        val request2 = GetBrandProductsRequest(
            productFilters = BrandProductsFilterRequest(
                brandProductFilters = listOf(
                    BrandProductFilter(
                        productViewColumn = BrandProductFilter.ProductViewColumn.PRODUCT_NAME,
                        type = BrandProductFilter.Type.STRING,
                        comparator = BrandProductFilter.Comparator.CONTAINS,
                        stringValue = "i",
                    ),
                ),
                bulkEditorV2Enabled = true,
            ),
        )
        with(brandUser.getBrandProducts(request2)) {
            assertThat(products.map { it.token })
                .containsExactlyInAnyOrderElementsOf(activeProductTokens + inactiveProductTokens)
            assertThat(totalResultsByState).assertTotalResultsCounts(active = 3, inactive = 4)
        }

        val request3 = GetBrandProductsRequest(
            productFilters = BrandProductsFilterRequest(
                brandProductFilters = listOf(
                    BrandProductFilter(
                        productViewColumn = BrandProductFilter.ProductViewColumn.PRODUCT_NAME,
                        type = BrandProductFilter.Type.STRING,
                        comparator = BrandProductFilter.Comparator.NOT_CONTAINS,
                        stringValue = "raft",
                    ),
                ),
                bulkEditorV2Enabled = true,
            ),
        )
        with(brandUser.getBrandProducts(request3)) {
            assertThat(products.map { it.token })
                .containsExactlyInAnyOrderElementsOf(activeProductTokens + inactiveProductTokens + backorderedProductTokens)
            assertThat(totalResultsByState).assertTotalResultsCounts(active = 3, inactive = 4, backordered = 5)
        }

        val request4 = GetBrandProductsRequest(
            productFilters = BrandProductsFilterRequest(
                brandProductFilters = listOf(
                    BrandProductFilter(
                        productViewColumn = BrandProductFilter.ProductViewColumn.PRODUCT_NAME,
                        type = BrandProductFilter.Type.STRING,
                        comparator = BrandProductFilter.Comparator.ENDS_WITH,
                        stringValue = "d",
                    ),
                ),
                bulkEditorV2Enabled = true,
            ),
        )
        with(brandUser.getBrandProducts(request4)) {
            assertThat(products.map { it.token }).containsExactlyInAnyOrderElementsOf(backorderedProductTokens)
            assertThat(totalResultsByState).assertTotalResultsCounts(backordered = 5)
        }

        val request5 = GetBrandProductsRequest(
            productFilters = BrandProductsFilterRequest(
                brandProductFilters = listOf(
                    BrandProductFilter(
                        productViewColumn = BrandProductFilter.ProductViewColumn.PRODUCT_NAME,
                        type = BrandProductFilter.Type.STRING,
                        comparator = BrandProductFilter.Comparator.STARTS_WITH,
                        stringValue = "d",
                    ),
                ),
                bulkEditorV2Enabled = true,
            ),
        )
        with(brandUser.getBrandProducts(request5)) {
            assertThat(products.map { it.token }).containsExactlyInAnyOrderElementsOf(draftProductTokens)
            assertThat(totalResultsByState).assertTotalResultsCounts(draft = 2)
        }

        // test product name starts with "Dra" or equal to "Active" or end with "ordered" works
        val request6 = GetBrandProductsRequest(
            productFilters = BrandProductsFilterRequest(
                brandProductFilters = listOf(
                    BrandProductFilter(
                        productViewColumn = BrandProductFilter.ProductViewColumn.PRODUCT_NAME,
                        type = BrandProductFilter.Type.STRING,
                        comparator = BrandProductFilter.Comparator.STARTS_WITH,
                        stringValue = "Dra",
                    ),
                    BrandProductFilter(
                        productViewColumn = BrandProductFilter.ProductViewColumn.PRODUCT_NAME,
                        type = BrandProductFilter.Type.STRING,
                        comparator = BrandProductFilter.Comparator.EQUAL_TO,
                        stringValue = "Active 1",
                    ),
                    BrandProductFilter(
                        productViewColumn = BrandProductFilter.ProductViewColumn.PRODUCT_NAME,
                        type = BrandProductFilter.Type.STRING,
                        comparator = BrandProductFilter.Comparator.ENDS_WITH,
                        stringValue = "ordered",
                    ),
                ),
                bulkEditorV2Enabled = true,
            ),
        )
        with(brandUser.getBrandProducts(request6)) {
            assertThat(products.map { it.token })
                .containsExactlyInAnyOrderElementsOf(draftProductTokens + activeProductTokens[0] + backorderedProductTokens)
            assertThat(totalResultsByState).assertTotalResultsCounts(draft = 2, active = 1, backordered = 5)
        }
    }

    @Test
    fun `search query`() {
        val draftProductTokens = (1..2).map { helper.createDraftProduct(index = it).token }
        val activeProductTokens = (1..2).map { helper.createActiveProduct(index = it).token }

        val request1 = GetBrandProductsRequest(
            productFilters = BrandProductsFilterRequest(
                query = null,
                bulkEditorV2Enabled = true,
            ),
        )
        with(brandUser.getBrandProducts(request1)) {
            assertThat(products.map { it.token })
                .containsExactlyInAnyOrderElementsOf(draftProductTokens + activeProductTokens)
            assertThat(totalResultsByState).assertTotalResultsCounts(draft = 2, active = 2)
        }

        val request2 = GetBrandProductsRequest(
            productFilters = BrandProductsFilterRequest(
                query = "draf",
                bulkEditorV2Enabled = true,
            ),
        )
        with(brandUser.getBrandProducts(request2)) {
            assertThat(products.map { it.token }).containsExactlyInAnyOrderElementsOf(draftProductTokens)
            assertThat(totalResultsByState).assertTotalResultsCounts(draft = 2)
        }

        // query search filter by product options brand code
        val product = productBuilderProvider.get()
            .setName("TEST")
            .setLifecycleState(PUBLISHED)
            .addProductOption(
                listOf(ProductVariation("Style", "Crew")),
                "WTSH-CR",
            )
            .build(brand)

        product.assertLifecycleState(PUBLISHED)

        val request3 = GetBrandProductsRequest(
            productFilters = BrandProductsFilterRequest(
                query = "WTS",
                bulkEditorV2Enabled = true,
            ),
        )
        // search sku using match.prefix
        with(brandUser.getBrandProducts(request3)) {
            assertThat(products.single().token).isEqualTo(product.token)
            assertThat(totalResultsByState).assertTotalResultsCounts(active = 1)
        }

        // tests below show that BrandProductsFilterRequest.query returns the same results as before our feature
        val request4 = GetBrandProductsRequest(
            productFilters = BrandProductsFilterRequest(
                query = "draf",
            ),
        )
        with(brandUser.getBrandProducts(request4)) {
            assertThat(products.map { it.token }).containsExactlyInAnyOrderElementsOf(draftProductTokens)
            assertThat(totalResultsByState).assertTotalResultsCounts(draft = 2)
        }
    }

    @Test
    fun `filter by brand product tag`() {
        val productTokens = (1..3).map {
            helper.createActiveProduct(index = it).token
        }

        val tags = brandUser.createBrandProductTag(
            productToken = productTokens.first()!!.toToken(),
            createBrandProductTagRequest = CreateBrandProductTagRequest(
                tagNames = listOf("tag-1"),
            ),
        ).brandProductTags

        // filter all products with brand product tag
        val request = GetBrandProductsRequest(
            productFilters = BrandProductsFilterRequest(
                brandProductFilters = listOf(
                    BrandProductFilter(
                        productViewColumn = BrandProductFilter.ProductViewColumn.BRAND_PRODUCT_TAG,
                        type = BrandProductFilter.Type.STRING,
                        comparator = BrandProductFilter.Comparator.EQUAL_TO,
                        stringValue = tags.single().token,
                    ),
                ),
                bulkEditorV2Enabled = true,
            ),
        )
        with(brandUser.getBrandProducts(request)) {
            assertThat(products.map { it.token }).containsExactlyInAnyOrder(productTokens.first())
            assertThat(totalResultsByState).assertTotalResultsCounts(active = 1)
        }
    }

    @Test
    fun `filter by brand product tag and inventory count`() {
        val tagNameToFilter = "tag-1"
        val inventoryCountToFilter = 20L
        val productNameTagAndAvailability = listOf(
            Triple(1, 10L, tagNameToFilter),
            Triple(2, inventoryCountToFilter, tagNameToFilter),
            Triple(3, inventoryCountToFilter, null),
        )

        val productNameTagAndAvailabilityMap =
            productNameTagAndAvailability.associate { (index, availableUnits, tagName) ->
                val product = helper.createActiveProduct(
                    index = index,
                    redOptionAvailableUnits = availableUnits,
                    blueOptionAvailableUnits = 0,
                )

                val tags = tagName?.let { tagName ->
                    brandUser.createBrandProductTag(
                        productToken = product.token!!.toToken(),
                        createBrandProductTagRequest = CreateBrandProductTagRequest(
                            tagNames = listOf(tagName),
                        ),
                    ).brandProductTags
                }.orEmpty()

                Triple(index, availableUnits, tagName) to Pair(product.token, tags)
            }

        // filter all products with brand product tag
        val request = GetBrandProductsRequest(
            productFilters = BrandProductsFilterRequest(
                brandProductFilters = listOf(
                    BrandProductFilter(
                        productViewColumn = BrandProductFilter.ProductViewColumn.BRAND_PRODUCT_TAG,
                        type = BrandProductFilter.Type.STRING,
                        comparator = BrandProductFilter.Comparator.EQUAL_TO,
                        stringValue = productNameTagAndAvailabilityMap[productNameTagAndAvailability[1]]?.second?.single()?.token,
                    ),
                    BrandProductFilter(
                        productViewColumn = BrandProductFilter.ProductViewColumn.INVENTORY_COUNT,
                        type = BrandProductFilter.Type.NUMBER,
                        comparator = BrandProductFilter.Comparator.EQUAL_TO,
                        intValue = productNameTagAndAvailability[1].second,
                    ),
                ),
                bulkEditorV2Enabled = true,
            ),
        )

        with(brandUser.getBrandProducts(request)) {
            assertThat(products.map { it.token }).containsExactlyInAnyOrderElementsOf(
                listOf(
                    productNameTagAndAvailabilityMap[productNameTagAndAvailability[1]]?.first,
                ),
            )
            assertThat(totalResultsByState).assertTotalResultsCounts(active = 1)
        }
    }

    @Test
    @RunJobs
    fun `filter by combinations of different type filters`() {
        clock.setNow(DateTime(2022, 3, 6, 0, 0, PACIFIC_TIMEZONE))

        helper.createDraftProduct(
            preorderable = true,
            expectedShipDate = DateTime(2022, 4, 9, 0, 0, PACIFIC_TIMEZONE),
            taxonomyType = "Coffee Beans",
            redOptionAvailableUnits = 30,
            blueOptionAvailableUnits = 50,
            index = 1,
        )

        val draftProductToken2 = helper.createDraftProduct(
            preorderable = true,
            expectedShipDate = DateTime(2022, 5, 10, 0, 0, PACIFIC_TIMEZONE),
            taxonomyType = "Garden Gnome",
            redOptionAvailableUnits = 10,
            blueOptionAvailableUnits = 70,
            index = 2,
        ).token

        // DateTime(2022, 3, 9, 0, 0, DateTimes.PACIFIC_TIMEZONE)
        clock.advance(3, TimeUnit.DAYS)

        helper.createDraftProduct(
            preorderable = false,
            taxonomyType = "Coffee Beans",
            redOptionAvailableUnits = 80,
            blueOptionAvailableUnits = 90,
            index = 3,
        )

        // DateTime(2022, 3, 14, 0, 0, DateTimes.PACIFIC_TIMEZONE)
        clock.advance(5, TimeUnit.DAYS)

        val activeProductToken1 = helper.createActiveProduct(
            preorderable = true,
            expectedShipDate = DateTime(2022, 4, 9, 0, 0, PACIFIC_TIMEZONE),
            taxonomyType = "Coffee Beans",
            redOptionAvailableUnits = 30,
            blueOptionAvailableUnits = 50,
            index = 1,
        ).token

        helper.createActiveProduct(
            preorderable = true,
            expectedShipDate = DateTime(2022, 5, 10, 0, 0, PACIFIC_TIMEZONE),
            taxonomyType = "Garden Gnome",
            redOptionAvailableUnits = 10,
            blueOptionAvailableUnits = 70,
            index = 2,
        )

        val activeProductToken3 = helper.createActiveProduct(
            preorderable = false,
            taxonomyType = "Coffee Beans",
            redOptionAvailableUnits = 80,
            blueOptionAvailableUnits = 90,
            index = 3,
        ).token

        val raincoatTaxonomyTypeToken = brandUser.getBrandProducts(
            GetBrandProductsRequest(
                paginationData = RequestPaginationData(pageNumber = 1),
                productFilters = BrandProductsFilterRequest(bulkEditorV2Enabled = true),
            ),
        )
            .productViewColumnFilterOptions.getValue(PRODUCT_TYPE.name)
            .filterOptionValues
            .single { it.name == "Coffee Beans" }
            .token

        val request1 = GetBrandProductsRequest(
            productFilters = BrandProductsFilterRequest(
                state = BrandProductsFilterRequest.StateCategory.PUBLISHED,
                brandProductFilters = listOf(
                    BrandProductFilter(
                        productViewColumn = PRODUCT_TYPE,
                        type = BrandProductFilter.Type.STRING,
                        comparator = BrandProductFilter.Comparator.EQUAL_TO,
                        stringValue = raincoatTaxonomyTypeToken,
                    ),
                    BrandProductFilter(
                        productViewColumn = BrandProductFilter.ProductViewColumn.PREORDERABLE,
                        type = BrandProductFilter.Type.BOOLEAN,
                        comparator = BrandProductFilter.Comparator.EQUAL_TO,
                        booleanValue = false,
                    ),
                ),
                bulkEditorV2Enabled = true,
            ),
        )
        with(brandUser.getBrandProducts(request1)) {
            assertThat(products.single().token).isEqualTo(activeProductToken3)
            assertThat(totalResultsByState).assertTotalResultsCounts(draft = 1, active = 1)
        }

        val request2 = GetBrandProductsRequest(
            productFilters = BrandProductsFilterRequest(
                brandProductFilters = listOf(
                    BrandProductFilter(
                        productViewColumn = BrandProductFilter.ProductViewColumn.PRODUCT_NAME,
                        type = BrandProductFilter.Type.STRING,
                        comparator = BrandProductFilter.Comparator.CONTAINS,
                        stringValue = "draft",
                    ),
                    BrandProductFilter(
                        productViewColumn = BrandProductFilter.ProductViewColumn.DATE_ADDED,
                        type = BrandProductFilter.Type.DATETIME_RANGE,
                        comparator = BrandProductFilter.Comparator.BETWEEN,
                        dateTimeRange = BrandProductFilter.DateTimeRange(
                            DateTime(2022, 3, 1, 0, 0, PACIFIC_TIMEZONE).millis,
                            DateTime(2022, 3, 8, 0, 0, PACIFIC_TIMEZONE).millis,
                        ),
                    ),
                    BrandProductFilter(
                        productViewColumn = BrandProductFilter.ProductViewColumn.FIRST_SHIP_DATE,
                        type = BrandProductFilter.Type.DATETIME_RANGE,
                        comparator = BrandProductFilter.Comparator.BETWEEN,
                        dateTimeRange = BrandProductFilter.DateTimeRange(
                            DateTime(2022, 5, 7, 0, 0, PACIFIC_TIMEZONE).millis,
                            DateTime(2022, 5, 12, 0, 0, PACIFIC_TIMEZONE).millis,
                        ),
                    ),
                ),
                bulkEditorV2Enabled = true,
            ),
        )
        with(brandUser.getBrandProducts(request2)) {
            assertThat(products.single().token).isEqualTo(draftProductToken2)
            assertThat(totalResultsByState).assertTotalResultsCounts(draft = 1)
        }

        val request3 = GetBrandProductsRequest(
            productFilters = BrandProductsFilterRequest(
                query = "active",
                brandProductFilters = listOf(
                    BrandProductFilter(
                        productViewColumn = BrandProductFilter.ProductViewColumn.INVENTORY_COUNT,
                        type = BrandProductFilter.Type.NUMBER,
                        comparator = BrandProductFilter.Comparator.LESS_THAN,
                        intValue = 100,
                    ),
                    BrandProductFilter(
                        productViewColumn = BrandProductFilter.ProductViewColumn.PRODUCT_NAME,
                        type = BrandProductFilter.Type.STRING,
                        comparator = BrandProductFilter.Comparator.ENDS_WITH,
                        stringValue = "1",
                    ),
                ),
                bulkEditorV2Enabled = true,
            ),
        )
        with(brandUser.getBrandProducts(request3)) {
            assertThat(products.single().token).isEqualTo(activeProductToken1)
            assertThat(totalResultsByState).assertTotalResultsCounts(active = 1)
        }
    }
}
