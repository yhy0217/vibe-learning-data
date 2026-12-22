package com.faire.layout.actions

import com.faire.category.CategoryPathIdentifiers
import com.faire.common.Token
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestWarningAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.events.ImpressionTester
import com.faire.layout.CoreLayoutSetting.ENABLE_SDUI_HEADER_COMMUNITY_COMPONENT_261001
import com.faire.layout.LayoutServiceSetting.FAIRE_SOURCE_SHOP_PAGE_SIZE
import com.faire.layout.MembershipTestUtils
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.page_template.FaireSourceShopPageSizeResolver.CONTROL_PAGE_SIZE
import com.faire.layout.users.RetailerUserTester
import com.faire.product_listing_quality.TestProductExperimentation
import com.faire.product_listing_quality.decision.ListingQualityProductContentDecisionsDynamoBackedDataProvider
import com.faire.product_listing_quality.decision.ProductContentDecision
import com.faire.product_listing_quality.logging.ProductImageDecisionKinesisRecorder
import com.faire.product_listing_quality.logging.ProductImageDecisionRecord
import com.faire.product_tiles.ProductTileSetting.MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103
import com.faire.proto.data.Component
import com.faire.proto.data.GetFaireSourceShopPageFilteredComponentsRequest
import com.faire.proto.data.GetFaireSourceShopPageFilteredComponentsResponse
import com.faire.proto.data.Image
import com.faire.proto.data.LeanProductTile
import com.faire.proto.data.RequestPaginationData
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.HeroImageRecommendation.ModelVersion
import com.faire.retailers.insider.MembershipEligibility
import com.faire.search.TestSearchServiceClient
import com.faire.search.filters.SearchFilterKeys.FAIRE_SOURCE_FILTER_KEY
import com.faire.settings.CoreProductListingQualitySettings.PRODUCT_IMAGE_DECISION_CACHE_ENABLED
import com.faire.settings.SettingsMutator
import com.faire.vendor.amazon.FakeKinesisFirehoseClient
import com.faire.vendor.amazon.KinesisFirehoseClient
import com.faire.vendor.amazon.dynamodb.FakeFaireDynamoDBClient
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.FAIRE_SOURCE)
internal class GetLayoutV3FaireSourceShopProductViewQueryTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var searchServiceClient: TestSearchServiceClient

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var membershipUtils: MembershipTestUtils

    @Inject
    private lateinit var impressionTester: ImpressionTester

    @Inject
    private lateinit var productExperimentation: TestProductExperimentation

    @Inject
    private lateinit var productContentDecisions: ListingQualityProductContentDecisionsDynamoBackedDataProvider

    @Inject
    private lateinit var faireDynamoDBClient: FakeFaireDynamoDBClient

    @Inject
    private lateinit var kinesisFirehoseClient: FakeKinesisFirehoseClient

    @Inject
    private lateinit var productImageDecisionKinesisRecorder: ProductImageDecisionKinesisRecorder

    private lateinit var retailer: RetailerUserTester

    @BeforeEach
    fun setup() {
        retailer = retailerUserTesterFactory.create()
        membershipUtils.enrollInInsider(retailer.token, MembershipEligibility.NAM_V4_LOW)
        settingsMutator.writeSingleValue(MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103, false)
        settingsMutator.writeSingleValue(ENABLE_SDUI_HEADER_COMMUNITY_COMPONENT_261001, false)
        settingsMutator.writeSingleValue(FAIRE_SOURCE_SHOP_PAGE_SIZE, CONTROL_PAGE_SIZE.toLong())
    }

    @Test
    fun `get filtered components with query uses search endpoint`() {
        val query = "handmade candles"
        val products = listOf(
            createProduct("Handmade Candle 1", "Candles"),
            createProduct("Handmade Candle 2", "Candles"),
        )
        overrideShopQueryProducts(query = query, productTokens = products)

        val response = retailer.getFaireSourceShopProductFilteredComponents(
            GetFaireSourceShopPageFilteredComponentsRequest(query = query),
        )

        assertValidFilteredComponentsResponse(
            response,
            expectedTotalResults = 2L,
            expectedPageNumber = 1L,
            expectedPageSize = CONTROL_PAGE_SIZE.toLong(),
        )
        assertThat(response.layoutComponents!!.components).hasSize(2)
        assertComponentsContainProducts(response.layoutComponents!!.components, products)
        assertShopQuerySearchPath(query = query)
    }

    @Test
    fun `get filtered components with query and filter keys combines both`() {
        val query = "handmade"
        val categoryFilterKey = "category:home|decor"
        val product = createProduct("Handmade Decor 1", "Home Decor")
        overrideShopQueryProducts(
            query = query,
            clientFilterKeys = listOf(categoryFilterKey),
            productTokens = listOf(product),
        )

        val response = retailer.getFaireSourceShopProductFilteredComponents(
            GetFaireSourceShopPageFilteredComponentsRequest(
                query = query,
                filterKeys = listOf(categoryFilterKey),
            ),
        )

        assertValidFilteredComponentsResponse(
            response,
            expectedTotalResults = 1L,
            expectedPageNumber = 1L,
            expectedPageSize = CONTROL_PAGE_SIZE.toLong(),
        )
        assertComponentsContainProducts(response.layoutComponents!!.components, listOf(product))
        assertShopQuerySearchPath(
            query = query,
            expectedClientFilterKeys = listOf(categoryFilterKey),
        )
    }

    @Test
    fun `get filtered components with query respects pagination`() {
        val query = "test products"
        val products = (1..5).map { index ->
            createProduct("Test product $index", "Test Type")
        }
        overrideShopQueryProducts(query = query, productTokens = products)

        val firstPageResponse = retailer.getFaireSourceShopProductFilteredComponents(
            GetFaireSourceShopPageFilteredComponentsRequest(
                query = query,
                paginationData = RequestPaginationData(pageNumber = 1L, pageSize = 3L),
            ),
        )
        assertValidFilteredComponentsResponse(firstPageResponse, expectedTotalResults = 5L, expectedPageNumber = 1L, expectedPageSize = 3L)
        assertThat(firstPageResponse.layoutComponents!!.components).hasSize(3)

        val secondPageResponse = retailer.getFaireSourceShopProductFilteredComponents(
            GetFaireSourceShopPageFilteredComponentsRequest(
                query = query,
                paginationData = RequestPaginationData(pageNumber = 2L, pageSize = 3L),
            ),
        )
        assertValidFilteredComponentsResponse(secondPageResponse, expectedTotalResults = 5L, expectedPageNumber = 2L, expectedPageSize = 3L)
        assertThat(secondPageResponse.layoutComponents!!.components).hasSize(2)
        assertShopQuerySearchPath(query = query)
    }

    @Test
    fun `shows empty result component when query search returns no products`() {
        val query = "nonexistent product search query"
        overrideShopQueryProducts(query = query, productTokens = listOf())

        val response = retailer.getFaireSourceShopProductFilteredComponents(
            GetFaireSourceShopPageFilteredComponentsRequest(query = query),
        )

        assertValidFilteredComponentsResponse(
            response,
            expectedTotalResults = 0L,
            expectedPageNumber = 1L,
            expectedPageSize = CONTROL_PAGE_SIZE.toLong(),
        )
        assertThat(response.layoutComponents!!.components).hasSize(1)
        with(response.layoutComponents!!.components.single()) {
            assertThat(headerComponent).isNotNull()
            assertThat(headerComponent!!.title!!.text).isEqualTo("No results match \"$query\"")
            assertThat(headerComponent!!.subTitle!!.text).isEqualTo("Try searching other keywords.")
            assertThat(loggingData!!.componentName).isEqualTo("NO_RESULTS_HEADER_COMPONENT")
        }
        assertShopQuerySearchPath(query = query)
    }

    @Test
    fun `blank and empty query fall back to category navigation`() {
        val faireSourceProducts = createAndOverrideFaireSourceProducts(2)
        overrideShopQueryProducts(query = "", productTokens = listOf())

        for (query in listOf("", "   ")) {
            val response = retailer.getFaireSourceShopProductFilteredComponents(
                GetFaireSourceShopPageFilteredComponentsRequest(query = query),
            )
            assertValidFilteredComponentsResponse(
                response,
                expectedTotalResults = 2L,
                expectedPageNumber = 1L,
                expectedPageSize = CONTROL_PAGE_SIZE.toLong(),
            )
            assertComponentsContainProducts(response.layoutComponents!!.components, faireSourceProducts)
            assertThat(searchServiceClient.getPreviousSearchFaireSourceHubCatNavRequest()).isNotNull()
            assertThat(searchServiceClient.getPreviousSearchFaireSourceShopProductsRequest()).isNull()
        }
    }

    @Test
    fun `query search honors returnDebugInfo`() {
        val query = "debug candles"
        val product = createProduct("Debug Candle", "Candles")
        overrideShopQueryProducts(query = query, productTokens = listOf(product))

        val withDebug = retailer.getFaireSourceShopProductFilteredComponents(
            GetFaireSourceShopPageFilteredComponentsRequest(query = query, returnDebugInfo = true),
        )
        assertShopQueryDebugRequested(expected = true)
        assertThat(productTiles(withDebug)).isNotEmpty().allSatisfy { tile ->
            assertThat(tile.retrievalAndRankingDebugInfo).isNotNull()
            assertThat(tile.retrievalAndRankingDebugInfo!!.retrievalDebugInfo!!.selectedSource!!.rank).isGreaterThan(0)
        }

        val withoutDebug = retailer.getFaireSourceShopProductFilteredComponents(
            GetFaireSourceShopPageFilteredComponentsRequest(query = query, returnDebugInfo = false),
        )
        assertShopQueryDebugRequested(expected = false)
        assertThat(productTiles(withoutDebug)).isNotEmpty().allSatisfy { tile ->
            assertThat(tile.retrievalAndRankingDebugInfo).isNull()
        }
    }

    @Test
    fun `query search propagates minted impression ids into hero image selection and impressions without missing id warnings`() {
        faireDynamoDBClient.createTableForProvider(productContentDecisions)
        settingsMutator.writeSingleValue(PRODUCT_IMAGE_DECISION_CACHE_ENABLED, false)
        productExperimentation.setupExperimentation(enableHisModelVersions = listOf(ModelVersion.HIS_BANDIT_V3))

        val brand = testSetupHelper.createBrand()
        val firstChosenImage = testSetupHelper.createImage(type = Image.Type.PRODUCT)
        val firstProduct = testSetupHelper.createProductForBrand(
            brandToken = brand.token,
            name = "Search Candle 1",
            taxonomyType = "Candles",
            categories = listOf("home", "home|decor"),
            images = listOf(testSetupHelper.createImage(type = Image.Type.HERO), firstChosenImage),
        )
        val secondChosenImage = testSetupHelper.createImage(type = Image.Type.PRODUCT)
        val secondProduct = testSetupHelper.createProductForBrand(
            brandToken = brand.token,
            name = "Search Candle 2",
            taxonomyType = "Candles",
            categories = listOf("home", "home|decor"),
            images = listOf(testSetupHelper.createImage(type = Image.Type.HERO), secondChosenImage),
        )
        seedBanditDecision(firstProduct.token, firstChosenImage.token!!.toToken())
        seedBanditDecision(secondProduct.token, secondChosenImage.token!!.toToken())

        val query = "bandit candles"
        overrideShopQueryProducts(
            query = query,
            productTokens = listOf(firstProduct.token, secondProduct.token),
        )
        kinesisFirehoseClient.reset()
        TestWarningAppender.takeEntries()

        val response = retailer.getFaireSourceShopProductFilteredComponents(
            GetFaireSourceShopPageFilteredComponentsRequest(query = query),
        )
        productImageDecisionKinesisRecorder.flush()

        val tiles = productTiles(response)
        assertThat(tiles).hasSize(2)
        val renderedImpressionIdByProductToken = tiles.associate { tile ->
            tile.product!!.token!! to tile.product!!.impressionId!!
        }
        assertThat(renderedImpressionIdByProductToken.values).allSatisfy { impressionId ->
            assertThat(impressionId).isNotBlank()
        }
        val renderedHeroImageByProductToken = tiles.associate { tile ->
            tile.product!!.token!! to tile.bestImage!!.token!!
        }
        assertThat(renderedHeroImageByProductToken).containsExactlyInAnyOrderEntriesOf(
            mapOf(
                firstProduct.token.id to firstChosenImage.token!!,
                secondProduct.token.id to secondChosenImage.token!!,
            ),
        )

        val recordedImpressionsByProductToken = impressionTester.getProductImpressions().associate { impression ->
            impression.productToken to impression.impressionId
        }
        assertThat(recordedImpressionsByProductToken)
            .containsExactlyInAnyOrderEntriesOf(renderedImpressionIdByProductToken)

        val decisionRecords = kinesisFirehoseClient
            .getRecordsOrThrow(KinesisFirehoseClient.LQ_PRODUCT_IMAGE_DECISIONS)
            .filterIsInstance<ProductImageDecisionRecord>()
        assertThat(decisionRecords).hasSize(2)
        assertThat(decisionRecords.associate { it.productToken to it.impressionId })
            .containsExactlyInAnyOrderEntriesOf(renderedImpressionIdByProductToken)

        val missingImpressionWarnings = TestWarningAppender.takeLastEntriesContaining { entry ->
            entry.message.contains("Missing impresison id")
        }
        assertThat(missingImpressionWarnings).isEmpty()
    }

    private fun seedBanditDecision(productToken: Token<PRODUCT>, chosenImageToken: Token<IMAGE>) {
        productContentDecisions.putItem(
            productToken,
            ProductContentDecision(
                productToken = productToken,
                heroImageBandit = ProductContentDecision.HeroImageBandit(
                    policyVersion = ModelVersion.HIS_BANDIT_V3.name,
                    arms = listOf(
                        ProductContentDecision.HeroImageBandit.Arm(chosenImageToken, propensity = 1.0),
                    ),
                ),
            ),
        )
    }

    private fun createProduct(name: String, taxonomyType: String): Token<PRODUCT> {
        return testSetupHelper.createProductForBrand(
            brandToken = testSetupHelper.createBrand().token,
            taxonomyType = taxonomyType,
            name = name,
            categories = listOf("home", "home|decor"),
        ).token
    }

    private fun createAndOverrideFaireSourceProducts(count: Int): List<Token<PRODUCT>> {
        val products = (1..count).map { index -> createProduct("Faire source product $index", "Test Product Type") }
        searchServiceClient.overrideProducts(
            categoryPathIdentifier = CategoryPathIdentifiers.FAIRE_SOURCE,
            filterKeys = listOf(),
            results = products,
        )
        return products
    }

    private fun overrideShopQueryProducts(
        query: String,
        productTokens: List<Token<PRODUCT>>,
        clientFilterKeys: List<String> = listOf(),
    ) {
        searchServiceClient.overrideFaireSourceShopProductsForQuery(
            query = query,
            filterKeys = clientFilterKeys,
            productTokens = productTokens,
        )
    }

    private fun assertShopQuerySearchPath(
        query: String,
        expectedClientFilterKeys: List<String> = listOf(),
    ) {
        val shopRequest = searchServiceClient.getPreviousSearchFaireSourceShopProductsRequest()
        assertThat(shopRequest).isNotNull()
        assertThat(shopRequest!!.query).isEqualTo(query)
        assertThat(shopRequest.filterKeys).containsExactlyElementsOf(expectedClientFilterKeys)
        assertThat(shopRequest.filterKeys).doesNotContain(FAIRE_SOURCE_FILTER_KEY)
        assertThat(searchServiceClient.getPreviousSearchProductsRpcSduiRequest()).isNull()
    }

    private fun assertShopQueryDebugRequested(expected: Boolean) {
        val actual = searchServiceClient.getPreviousSearchFaireSourceShopProductsRequest()!!
            .returnRetrievalAndRankingDebugInfo
        assertThat(actual == true).isEqualTo(expected)
    }

    private fun productTiles(response: GetFaireSourceShopPageFilteredComponentsResponse): List<LeanProductTile> =
        response.layoutComponents!!.components.mapNotNull {
            it.tileWrapperComponent?.tile?.productWithBrandInfoTile?.product
        }

    private fun assertValidFilteredComponentsResponse(
        response: GetFaireSourceShopPageFilteredComponentsResponse,
        expectedTotalResults: Long,
        expectedPageNumber: Long,
        expectedPageSize: Long,
    ) {
        assertThat(response.layoutComponents).isNotNull()
        assertThat(response.layoutComponents!!.layout).isNotNull()
        assertThat(response.layoutComponents!!.layout!!.flowLayout).isNotNull()
        assertThat(response.paginationData).isNotNull()
        assertThat(response.paginationData!!.totalResults).isEqualTo(expectedTotalResults)
        assertThat(response.paginationData!!.pageNumber).isEqualTo(expectedPageNumber)
        assertThat(response.paginationData!!.pageSize).isEqualTo(expectedPageSize)
        assertThat(response.formattedTotalResultsCount).isEqualTo(expectedTotalResults.toString())
        assertThat(response.aboveFilterBarLayoutComponents).isNull()
    }

    private fun assertComponentsContainProducts(
        components: List<Component>,
        expectedProducts: List<Token<PRODUCT>>,
    ) {
        val actualProductTokens = components.mapNotNull { component ->
            component.tileWrapperComponent?.tile?.productWithBrandInfoTile?.product?.product?.token
        }
        assertThat(actualProductTokens).containsExactlyInAnyOrderElementsOf(expectedProducts.map { it.id })
    }
}
