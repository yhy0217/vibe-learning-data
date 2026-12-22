package com.faire.catalogs.products
import com.faire.api.isBadRequest
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.queries.TaxonomyTypeQueries
import com.faire.catalogs.persistence.taxonomy.entities.DbCatalogTaxonomyTypeTable
import com.faire.catalogs.settings.CatalogsTranslatedStringsSettings.ENABLE_DYNAMO_LOCALIZATION_READS_FOR_TAXONOMY_TYPES_IN_CATALOGS_261130
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test_scenario.CatalogsBrandAndRetailerAndAdminTestScenario
import com.faire.common.Token
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.core.event.ServiceEventFixture
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.TRANSLATIONS
import com.faire.core.localization.LocalizableStringExtractor
import com.faire.core.localization.persistence.LocalizationDataWriter
import com.faire.core.localization.persistence.Translation
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.crm.campaigns.CoreBrandMarketingSetting.ENABLE_LOCALIZED_EMAIL_CAMPAIGN
import com.faire.localization.LocaleKey
import com.faire.localization.LocalizableStringIdentifier
import com.faire.localization.Translation.State
import com.faire.localization.TranslationSource
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.products.taxonomy.createTaxonomyType
import com.faire.products.taxonomy.createTaxonomyTypeLocalizedData
import com.faire.proto.data.RequestPaginationData
import com.faire.proto.languages.Language
import com.faire.proto.product.BrandProductFilter
import com.faire.proto.product.BrandProductFilter.ProductViewColumn.PRODUCT_TYPE
import com.faire.proto.product.BrandProductsFilterRequest
import com.faire.proto.product.GetBrandProductsRequest
import com.faire.proto.product.GetBrandProductsResponse
import com.faire.proto.product.GetBrandProductsResponse.FilterOptions
import com.faire.proto.product.GetBrandProductsResponse.FilterOptions.FilterOptionValue
import com.faire.scenario.TestScenarioRunner
import com.faire.settings.SettingsMutator
import com.faire.taxonomy.ReplicatedTaxonomyTypeTestUtils
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import com.faire.localization.Translation as ReplicatedTranslation

private const val DYNAMO_TAXONOMY_TYPE_NAME = "Candle Holder"

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class CatalogBrandProductsApiFilterOptionsTest {

    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var helperFactory: CatalogBrandProductsApiTestHelper.Factory

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var categoryTestUtils: ReplicatedTaxonomyTypeTestUtils

    @Inject
    private lateinit var testScenarioFactory: CatalogsBrandAndRetailerAndAdminTestScenario.Factory

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var localizableStringExtractor: LocalizableStringExtractor

    @Inject
    private lateinit var localizationDataWriter: LocalizationDataWriter

    @Inject
    private lateinit var clock: TestClock

    private lateinit var brand: BrandEvent

    private lateinit var brandUser: BrandUserTester

    private lateinit var helper: CatalogBrandProductsApiTestHelper

    @BeforeEach
    fun setUp() {
        val testScenario = testScenarioRunner.setup(testScenarioFactory)
        brand = testScenario.brand
        brandUser = testScenario.brandUserTester

        categoryTestUtils.createTaxonomiesForTest()

        helper = helperFactory.create(brand, brandUser)
    }

    @Test
    fun `validates BrandProductFilters`() {
        val invalidProductViewColumnFilters = BrandProductsFilterRequest(
            brandProductFilters = listOf(
                BrandProductFilter(
                    productViewColumn = null,
                    type = BrandProductFilter.Type.NUMBER,
                    comparator = BrandProductFilter.Comparator.EQUAL_TO,
                    intValue = 1,
                ),
            ),
        )
        assertThatThrownBy {
            brandUser.getBrandProducts(GetBrandProductsRequest(productFilters = invalidProductViewColumnFilters))
        }.isBadRequest("Invalid productViewColumn")

        val invalidTypeFilters = BrandProductsFilterRequest(
            brandProductFilters = listOf(
                BrandProductFilter(
                    productViewColumn = BrandProductFilter.ProductViewColumn.PRODUCT_NAME,
                    type = null,
                    comparator = BrandProductFilter.Comparator.EQUAL_TO,
                    stringValue = "test",
                ),
            ),
        )
        assertThatThrownBy {
            brandUser.getBrandProducts(GetBrandProductsRequest(productFilters = invalidTypeFilters))
        }.isBadRequest("Invalid type")

        val invalidComparatorFilters = BrandProductsFilterRequest(
            brandProductFilters = listOf(
                BrandProductFilter(
                    productViewColumn = BrandProductFilter.ProductViewColumn.INVENTORY_COUNT,
                    type = BrandProductFilter.Type.NUMBER,
                    comparator = BrandProductFilter.Comparator.BETWEEN,
                    intValue = 1,
                ),
            ),
        )
        assertThatThrownBy {
            brandUser.getBrandProducts(GetBrandProductsRequest(productFilters = invalidComparatorFilters))
        }.isBadRequest("Invalid productViewColumn, comparator combination")

        val invalidValueFilters = BrandProductsFilterRequest(
            brandProductFilters = listOf(
                BrandProductFilter(
                    productViewColumn = BrandProductFilter.ProductViewColumn.INVENTORY_COUNT,
                    type = BrandProductFilter.Type.NUMBER,
                    comparator = BrandProductFilter.Comparator.EQUAL_TO,
                    intValue = null,
                ),
            ),
        )
        assertThatThrownBy {
            brandUser.getBrandProducts(GetBrandProductsRequest(productFilters = invalidValueFilters))
        }.isBadRequest("Invalid productViewColumn, value combination")
    }

    @Test
    fun `populates productViewColumnFilterOptions`() {
        assertThat(brandUser.getBrandProducts(GetBrandProductsRequest()).productViewColumnFilterOptions).isNotEmpty()
    }

    @Test
    fun `populate productViewColumnFilterOptions for product type`() {
        // without any products, there will be no filter option values for product type
        with(
            brandUser.getBrandProducts(
                GetBrandProductsRequest(
                    paginationData = RequestPaginationData(pageNumber = 1),
                    productFilters = BrandProductsFilterRequest(bulkEditorV2Enabled = true),
                ),
            ),
        ) {
            assertThat(products).isEmpty()
            assertThat(totalResultsByState).assertTotalResultsCounts(
                draft = 0,
                active = 0,
                inactive = 0,
                outOfStock = 0,
                backordered = 0,
            )
            assertThat(productViewColumnFilterOptions).hasSize(1)
            assertThat(productViewColumnFilterOptions[PRODUCT_TYPE.name]).isEqualTo(FilterOptions(listOf()))
        }

        val draftRaincoatProductTokens = (1..2).map {
            helper.createDraftProduct(preorderable = true, taxonomyType = "Coffee Beans", index = it).token
        }

        val activeJoggerProducts = (1..2).map {
            helper.createActiveProduct(taxonomyType = "Bird Bath", index = it).token
        }

        val activeDressProductTokens = (1..2).map {
            helper.createActiveProduct(preorderable = true, taxonomyType = "Bath Caddy", index = it).token
        }

        val raincoatTaxonomyTypeToken = getTaxonomyTypeToken("Coffee Beans")
        val dressTaxonomyTypeToken = getTaxonomyTypeToken("Bath Caddy")
        val joggerTaxonomyTypeToken = getTaxonomyTypeToken("Bird Bath")

        with(
            brandUser.getBrandProducts(
                GetBrandProductsRequest(
                    paginationData = RequestPaginationData(pageNumber = 1),
                    productFilters = BrandProductsFilterRequest(bulkEditorV2Enabled = true),
                ),
            ),
        ) {
            assertThat(products.map { it.token }).containsExactlyInAnyOrderElementsOf(
                draftRaincoatProductTokens + activeJoggerProducts + activeDressProductTokens,
            )
            assertThat(totalResultsByState).assertTotalResultsCounts(draft = 2, active = 4)
            assertThat(productViewColumnFilterOptions).hasSize(1)
            assertThat(productViewColumnFilterOptions[PRODUCT_TYPE.name]).isEqualTo(
                FilterOptions(
                    listOf(
                        FilterOptionValue(dressTaxonomyTypeToken, "Bath Caddy"),
                        FilterOptionValue(joggerTaxonomyTypeToken, "Bird Bath"),
                        FilterOptionValue(raincoatTaxonomyTypeToken, "Coffee Beans"),
                    ),
                ),
            )
        }

        val request = GetBrandProductsRequest(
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

        with(brandUser.getBrandProducts(request)) {
            assertThat(products.map { it.token }).containsExactlyInAnyOrderElementsOf(
                draftRaincoatProductTokens + activeDressProductTokens,
            )
            assertThat(totalResultsByState).assertTotalResultsCounts(draft = 2, active = 2)
            assertThat(productViewColumnFilterOptions).hasSize(1)
            assertThat(productViewColumnFilterOptions[PRODUCT_TYPE.name]).isEqualTo(
                FilterOptions(
                    listOf(
                        FilterOptionValue(dressTaxonomyTypeToken, "Bath Caddy"),
                        FilterOptionValue(raincoatTaxonomyTypeToken, "Coffee Beans"),
                    ),
                ),
            )
        }

        // populated productViewColumnFilterOptions should display product type of all filtered product
        // applying pagination will not affect productViewColumnFilterOptions
        val requestWithPagination = GetBrandProductsRequest(
            paginationData = RequestPaginationData(pageNumber = 1, pageSize = 2),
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

        with(brandUser.getBrandProducts(requestWithPagination)) {
            assertThat(products.map { it.token }).containsExactlyInAnyOrderElementsOf(activeDressProductTokens)
            assertThat(totalResultsByState).assertTotalResultsCounts(draft = 2, active = 2)
            assertThat(productViewColumnFilterOptions).hasSize(1)
            assertThat(productViewColumnFilterOptions[PRODUCT_TYPE.name]).isEqualTo(
                FilterOptions(
                    listOf(
                        FilterOptionValue(dressTaxonomyTypeToken, "Bath Caddy"),
                        FilterOptionValue(raincoatTaxonomyTypeToken, "Coffee Beans"),
                    ),
                ),
            )
        }

        // test with a product that has null taxonomy type
        val draftProductToken = helper.createDraftProduct(index = 9).token
        with(
            brandUser.getBrandProducts(
                GetBrandProductsRequest(
                    paginationData = RequestPaginationData(pageNumber = 1),
                    productFilters = BrandProductsFilterRequest(bulkEditorV2Enabled = true),
                ),
            ),
        ) {
            assertThat(products.map { it.token }).containsExactlyInAnyOrderElementsOf(
                draftRaincoatProductTokens + activeJoggerProducts + activeDressProductTokens + draftProductToken,
            )
            assertThat(totalResultsByState).assertTotalResultsCounts(draft = 3, active = 4)
            assertThat(productViewColumnFilterOptions).hasSize(1)
            assertThat(productViewColumnFilterOptions[PRODUCT_TYPE.name]).isEqualTo(
                FilterOptions(
                    listOf(
                        FilterOptionValue(dressTaxonomyTypeToken, "Bath Caddy"),
                        FilterOptionValue(joggerTaxonomyTypeToken, "Bird Bath"),
                        FilterOptionValue(raincoatTaxonomyTypeToken, "Coffee Beans"),
                    ),
                ),
            )
        }
    }

    @Test
    @RunJobs([TRANSLATIONS])
    fun `populate productViewColumnFilterOptions with localized name for product type`() {
        settingsMutator.writeSingleValue(ENABLE_LOCALIZED_EMAIL_CAMPAIGN, false)

        helper.createActiveProduct(taxonomyType = "Bath Caddy", index = 1)
        val dressTaxonomyTypeToken = getTaxonomyTypeToken("Bath Caddy")

        // current behaviour
        val request = GetBrandProductsRequest(
            paginationData = RequestPaginationData(pageNumber = 1),
            productFilters = BrandProductsFilterRequest(bulkEditorV2Enabled = true),
        )
        with(brandUser.getBrandProducts(request = request)) {
            assertThat(products.single().name).isEqualTo("Active 1")
            assertThat(productViewColumnFilterOptions).hasSize(1)
            assertThat(productViewColumnFilterOptions[PRODUCT_TYPE.name]).isEqualTo(
                FilterOptions(
                    listOf(
                        FilterOptionValue(dressTaxonomyTypeToken, "Bath Caddy"),
                    ),
                ),
            )
        }

        val deuRequest = GetBrandProductsRequest(
            paginationData = RequestPaginationData(pageNumber = 1),
            overrideLanguage = Language.DEU,
            productFilters = BrandProductsFilterRequest(bulkEditorV2Enabled = true),
        )
        // setting off but passing in override language
        with(brandUser.getBrandProducts(request = deuRequest)) {
            assertThat(products.single().name).isEqualTo("Active 1")
            assertThat(productViewColumnFilterOptions).hasSize(1)
            assertThat(productViewColumnFilterOptions[PRODUCT_TYPE.name]).isEqualTo(
                FilterOptions(
                    listOf(
                        FilterOptionValue(dressTaxonomyTypeToken, "Bath Caddy"),
                    ),
                ),
            )
        }

        settingsMutator.writeSingleValue(ENABLE_LOCALIZED_EMAIL_CAMPAIGN, true)

        // setting on but passing no override
        with(brandUser.getBrandProducts(request = request)) {
            assertThat(products.single().name).isEqualTo("Active 1")
            assertThat(productViewColumnFilterOptions).hasSize(1)
            assertThat(productViewColumnFilterOptions[PRODUCT_TYPE.name]).isEqualTo(
                FilterOptions(
                    listOf(
                        FilterOptionValue(dressTaxonomyTypeToken, "Bath Caddy"),
                    ),
                ),
            )
        }

        // setting on and passing override
        with(brandUser.getBrandProducts(request = deuRequest)) {
            assertThat(products.single().name).isEqualTo("de:Active 1")
            assertThat(productViewColumnFilterOptions).hasSize(1)
            assertThat(productViewColumnFilterOptions[PRODUCT_TYPE.name]).isEqualTo(
                FilterOptions(
                    listOf(
                        FilterOptionValue(dressTaxonomyTypeToken, "de:Bath Caddy"),
                    ),
                ),
            )
        }

        // make sure ordering still works with localized taxonomy type
        helper.createActiveProduct(taxonomyType = "Coffee Beans", index = 1)
        helper.createActiveProduct(taxonomyType = "Bird Bath", index = 1)
        val joggerTaxonomyTypeToken = getTaxonomyTypeToken("Bird Bath")
        val raincoatTaxonomyTypeToken = getTaxonomyTypeToken("Coffee Beans")

        with(brandUser.getBrandProducts(request = deuRequest)) {
            assertThat(products).hasSize(3)
            assertThat(productViewColumnFilterOptions).hasSize(1)
            assertThat(productViewColumnFilterOptions[PRODUCT_TYPE.name]).isEqualTo(
                FilterOptions(
                    listOf(
                        FilterOptionValue(dressTaxonomyTypeToken, "de:Bath Caddy"),
                        FilterOptionValue(joggerTaxonomyTypeToken, "de:Bird Bath"),
                        FilterOptionValue(raincoatTaxonomyTypeToken, "de:Coffee Beans"),
                    ),
                ),
            )
        }
    }

    @Test
    @RunJobs([TRANSLATIONS])
    fun `can override the language of the products when searching`() {
        settingsMutator.writeSingleValue(ENABLE_LOCALIZED_EMAIL_CAMPAIGN, false)

        helper.createActiveProduct(index = 1)

        // current behaviour
        val request = GetBrandProductsRequest(
            paginationData = RequestPaginationData(pageNumber = 1),
            productFilters = BrandProductsFilterRequest(bulkEditorV2Enabled = true),
        )
        assertThat(brandUser.getBrandProducts(request = request).products.single().name).isEqualTo("Active 1")

        val deuRequest = GetBrandProductsRequest(
            paginationData = RequestPaginationData(pageNumber = 1),
            overrideLanguage = Language.DEU,
            productFilters = BrandProductsFilterRequest(bulkEditorV2Enabled = true),
        )
        // setting off but passing in override language
        assertThat(brandUser.getBrandProducts(request = deuRequest).products.single().name).isEqualTo("Active 1")

        settingsMutator.writeSingleValue(ENABLE_LOCALIZED_EMAIL_CAMPAIGN, true)

        // setting on but passing no override
        assertThat(brandUser.getBrandProducts(request = request).products.single().name).isEqualTo("Active 1")

        // setting on and passing override
        assertThat(brandUser.getBrandProducts(request = deuRequest).products.single().name).isEqualTo("de:Active 1")
    }

    @Test
    fun `an overridden language reads taxonomy type text from Dynamo while the type read toggle is on`() {
        settingsMutator.writeSingleValue(ENABLE_LOCALIZED_EMAIL_CAMPAIGN, true)
        val taxonomyTypeToken = createTaxonomyTypeWithGermanTranslations(DYNAMO_TAXONOMY_TYPE_NAME)
        helper.createActiveProduct(taxonomyType = DYNAMO_TAXONOMY_TYPE_NAME, index = 1)
        val deuRequest = GetBrandProductsRequest(
            paginationData = RequestPaginationData(pageNumber = 1),
            overrideLanguage = Language.DEU,
            productFilters = BrandProductsFilterRequest(bulkEditorV2Enabled = true),
        )

        assertGermanTaxonomyTypeName(
            response = brandUser.getBrandProducts(request = deuRequest),
            taxonomyTypeToken = taxonomyTypeToken,
            expectedName = "dynamo-de:$DYNAMO_TAXONOMY_TYPE_NAME",
        )

        settingsMutator.writeSingleValue(ENABLE_DYNAMO_LOCALIZATION_READS_FOR_TAXONOMY_TYPES_IN_CATALOGS_261130, false)

        assertGermanTaxonomyTypeName(
            response = brandUser.getBrandProducts(request = deuRequest),
            taxonomyTypeToken = taxonomyTypeToken,
            expectedName = "crdb-de:$DYNAMO_TAXONOMY_TYPE_NAME",
        )
    }

    private fun assertGermanTaxonomyTypeName(
        response: GetBrandProductsResponse,
        taxonomyTypeToken: Token<TAXONOMY_TYPE>,
        expectedName: String,
    ) {
        assertThat(response.productViewColumnFilterOptions[PRODUCT_TYPE.name]).isEqualTo(
            FilterOptions(listOf(FilterOptionValue(taxonomyTypeToken.id, expectedName))),
        )
        assertThat(response.products.single().taxonomyType!!.name).isEqualTo(expectedName)
    }

    private fun createTaxonomyTypeWithGermanTranslations(name: String): Token<TAXONOMY_TYPE> {
        val taxonomyTypeToken = serviceEventFixture.createTaxonomyType(
            name = name,
            groupName = name,
            nameLocalizableStringId = LocalizableStringIdentifier.generate(),
            groupNameLocalizableStringId = LocalizableStringIdentifier.generate(),
        ).token
        serviceEventFixture.createTaxonomyTypeLocalizedData(
            taxonomyTypeToken = taxonomyTypeToken,
            localeKey = LocaleKey.GERMAN,
            nameTranslation = ReplicatedTranslation.userProvided("crdb-de:$name"),
            groupNameTranslation = ReplicatedTranslation.userProvided("crdb-de:$name"),
        )
        transactor.callPrimary { session ->
            val dbTaxonomyType = TaxonomyTypeQueries.getTypeByTokenOrNull(session, taxonomyTypeToken)!!
            for ((stringId, sourceText) in localizableStringExtractor.extract(dbTaxonomyType)) {
                localizationDataWriter.createOrUpdateTranslation(
                    stringId = stringId,
                    sourceText = sourceText,
                    sourceLocale = LocaleKey.ENGLISH,
                    translation = Translation(
                        text = "dynamo-de:$sourceText",
                        source = TranslationSource.FAKE,
                        locale = LocaleKey.GERMAN,
                        state = State.TRANSLATED,
                        createdAt = clock.currentInstant(),
                        updatedAt = clock.currentInstant(),
                    ),
                )
            }
        }
        return taxonomyTypeToken
    }

    private fun getTaxonomyTypeToken(name: String): String {
        return transactor.callPrimaryReadOnly { session ->
            session.createYawnCriteria(DbCatalogTaxonomyTypeTable) { taxonomyType ->
                addEq(taxonomyType.name, name)
            }.uniqueResult()!!
                .token
                .id
        }
    }
}
