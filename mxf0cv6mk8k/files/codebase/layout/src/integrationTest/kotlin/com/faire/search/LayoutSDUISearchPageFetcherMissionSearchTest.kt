package com.faire.search

import com.faire.catalogs.products.ProductEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.observability.metrics.test.MetricAssert
import com.faire.core.time.TestClock
import com.faire.data.provider.DataProviderTester
import com.faire.events.ImpressionTester
import com.faire.events.ImpressionsRecorder
import com.faire.inference.features.FakeStreamingFeatureStoreServiceClient
import com.faire.layout.CoreLayoutSetting.ENABLE_SDUI_HEADER_COMMUNITY_COMPONENT_261001
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.layout_template.TestSearchPageTemplate
import com.faire.layout.page_template.PageTemplates
import com.faire.layout.page_template.ProductSearchPageTemplates.Companion.MISSION_SEARCH_HEADER_COMPONENT
import com.faire.layout.search.SearchMissionEmailCandidatesDynamoDataProvider
import com.faire.layout.search.SearchMissionEmailCandidatesDynamoDataProvider.SearchMissionEmailCandidate
import com.faire.layout.search.SearchMissionsDynamoBackedDataProvider
import com.faire.layout.search.SearchMissionsDynamoBackedDataProvider.SearchMission
import com.faire.layout.users.RetailerUserTester
import com.faire.product_tiles.ProductTileSetting
import com.faire.product_tiles.ProductTileSetting.MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103
import com.faire.proto.badges.Badge
import com.faire.proto.data.FilterSection
import com.faire.proto.data.GetSearchPageSDUIFilteredComponentsResponse
import com.faire.proto.data.Image
import com.faire.proto.data.RefinementContainer
import com.faire.proto.data.RefinementPill
import com.faire.proto.data.SearchPageStreamEvent
import com.faire.proto.data.SearchProductFilterSectionsRpcResponse
import com.faire.proto.data.Spacing
import com.faire.proto.inference.streaming.ProductForStreamingClickedProduct
import com.faire.proto.inference.streaming.StreamingClickedProduct
import com.faire.proto.logging.ProductSurfaceContainer.SEARCH_PRODUCT_RESULTS_MISSIONS_RESULTS_GRID
import com.faire.proto.rfc3339.Timestamp
import com.faire.settings.SettingsMutator
import com.google.gson.Gson
import com.google.gson.JsonObject
import com.google.inject.Provides
import com.google.inject.util.Modules
import jakarta.inject.Inject
import jakarta.inject.Named
import jakarta.inject.Singleton
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.Duration

@MiskTest(startService = true)
@TagProductArea(ProductArea.SEARCH)
internal class LayoutSDUISearchPageFetcherMissionSearchTest {
    @MiskTestModule
    val module = Modules
        .override(TestLayoutAppModule())
        .with(
            object : KAbstractModule() {
                @Provides
                @Singleton
                @Named("searchPageTemplates")
                fun providesSearchPageTemplates(): PageTemplates<*> = TestSearchPageTemplate()
            },
        )

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var searchServiceClient: TestSearchServiceClient

    @Inject
    private lateinit var impressionsRecorder: ImpressionsRecorder

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var dataProviderTester: DataProviderTester

    @Inject
    private lateinit var missionsDynamoProvider: SearchMissionsDynamoBackedDataProvider

    @Inject
    private lateinit var emailCandidatesDynamoProvider: SearchMissionEmailCandidatesDynamoDataProvider

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var streamingFeatureStoreServiceClient: FakeStreamingFeatureStoreServiceClient

    @Inject
    private lateinit var impressionTester: ImpressionTester

    @Inject
    private lateinit var gson: Gson

    private lateinit var retailerUser: RetailerUserTester

    @BeforeEach
    fun beforeEach() {
        retailerUser = retailerUserTesterFactory.create()
        settingsMutator.writeSingleValue(ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_SEARCH_260708, false)
    }

    @Test
    fun `mission search returns header with mission summary and basis queries`() {
        val brand = testSetupHelper.createBrand()
        val products = createProductsForBrand(brand.token, count = 5)

        insertMission(
            missionToken = "m1",
            missionSummary = "Outdoor Living",
            basisQueries = listOf("patio furniture", "garden decor"),
            newQueries = listOf("outdoor chairs"),
        )

        searchServiceClient.overrideProductsForQuery(
            query = "outdoor chairs",
            filterKeys = listOf(),
            productTokens = products.map { it.token },
            productImpressionIds = products.map { impressionsRecorder.generateImpressionId() },
        )

        val response = retailerUser.getSearchPageSDUIFilteredComponents(
            query = null,
            pageNumber = 1L,
            missionToken = "m1",
        )
        clearExpectedImpressionErrors()

        val headerComponents = response.aboveFilterBarLayoutComponents?.components.orEmpty()
        assertThat(headerComponents).isNotEmpty()
        val header = headerComponents.first()
        assertThat(header.loggingData?.componentName).isEqualTo(MISSION_SEARCH_HEADER_COMPONENT)
    }

    @Test
    fun `mission search past the last page returns a no-results header titled with the mission summary`() {
        settingsMutator.writeSingleValue(ENABLE_SDUI_HEADER_COMMUNITY_COMPONENT_261001, false)
        val brand = testSetupHelper.createBrand()
        // pageSize is 6, so 5 products all fit on page 1 and page 2 is out of bounds.
        val products = createProductsForBrand(brand.token, count = 5)

        insertMission(
            missionToken = "m1",
            missionSummary = "Outdoor Living",
            basisQueries = listOf("patio furniture"),
            newQueries = listOf("outdoor chairs"),
        )

        searchServiceClient.overrideProductsForQuery(
            query = "outdoor chairs",
            filterKeys = listOf(),
            productTokens = products.map { it.token },
            productImpressionIds = products.map { impressionsRecorder.generateImpressionId() },
        )

        val response = retailerUser.getSearchPageSDUIFilteredComponents(
            query = null,
            pageNumber = 2L,
            missionToken = "m1",
        )
        clearExpectedImpressionErrors()

        val noResultsHeader = response.layoutComponents?.components.orEmpty()
            .single { it.loggingData?.componentName == "NO_RESULTS_HEADER_COMPONENT" }
        assertThat(noResultsHeader.headerComponent?.title?.text).isEqualTo("No results for Outdoor Living")
        assertThat(response.productTokens).isEmpty()
    }

    @Test
    fun `mission search falls back to the sent email candidate once the mission is no longer live`() {
        val brand = testSetupHelper.createBrand()
        val products = createProductsForBrand(brand.token, count = 3)
        insertSentEmailCandidate(missionToken = "m1", newQueries = listOf("summer hats"))
        searchServiceClient.overrideProductsForQuery(
            query = "summer hats",
            filterKeys = listOf(),
            productTokens = products.map { it.token },
            productImpressionIds = products.map { impressionsRecorder.generateImpressionId() },
        )

        val response = fetchMissionPage()

        assertThat(response.aboveFilterBarLayoutComponents?.components.orEmpty().map { it.loggingData?.componentName })
            .containsExactly(MISSION_SEARCH_HEADER_COMPONENT)
        assertThat(response.productTokens).containsExactlyElementsOf(products.map { it.token.id })
    }

    @Test
    fun `mission search for a mission that cannot be resolved returns an unavailable header`() {
        settingsMutator.writeSingleValue(ENABLE_SDUI_HEADER_COMMUNITY_COMPONENT_261001, false)

        val response = retailerUser.getSearchPageSDUIFilteredComponents(
            query = null,
            pageNumber = 1L,
            missionToken = "nonexistent",
        )

        val noResultsHeader = response.layoutComponents?.components.orEmpty()
            .single { it.loggingData?.componentName == "NO_RESULTS_HEADER_COMPONENT" }
        assertThat(noResultsHeader.headerComponent?.title?.text)
            .isEqualTo("These recommendations are no longer available")
        assertThat(noResultsHeader.onView.mapNotNull { it.assignSetting?.settingName })
            .doesNotContain(MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103.name)
        assertThat(response.productTokens).isEmpty()
        MetricAssert.assertThatMetric(LayoutSDUISearchPageUnresolvedMissionMetric).withAnyLabels().hasCountOf(1)
    }

    @Test
    fun `mission search stream for a mission that cannot be resolved emits only an unavailable header`() {
        settingsMutator.writeSingleValue(ENABLE_SDUI_HEADER_COMMUNITY_COMPONENT_261001, false)

        val filteredComponents = retailerUser.getSearchPageSDUIStream(
            query = null,
            pageNumber = 1L,
            skipRefinements = true,
            missionToken = "nonexistent",
        ).mapNotNull { gson.fromJson(it.data, SearchPageStreamEvent::class.java).filteredComponents }

        val response = filteredComponents.single()
        val noResultsHeader = response.layoutComponents?.components.orEmpty()
            .single { it.loggingData?.componentName == "NO_RESULTS_HEADER_COMPONENT" }
        assertThat(noResultsHeader.headerComponent?.title?.text)
            .isEqualTo("These recommendations are no longer available")
        assertThat(response.productTokens).isEmpty()
    }

    @Test
    fun `mission search returns products from mission queries`() {
        val brand = testSetupHelper.createBrand()
        val products = createProductsForBrand(brand.token, count = 3)

        insertMission(
            missionToken = "m1",
            missionSummary = "Summer Essentials",
            basisQueries = listOf("sunglasses"),
            newQueries = listOf("summer hats"),
        )

        searchServiceClient.overrideProductsForQuery(
            query = "summer hats",
            filterKeys = listOf(),
            productTokens = products.map { it.token },
            productImpressionIds = products.map { impressionsRecorder.generateImpressionId() },
        )

        val response = retailerUser.getSearchPageSDUIFilteredComponents(
            query = null,
            pageNumber = 1L,
            missionToken = "m1",
        )
        clearExpectedImpressionErrors()

        assertThat(response.productTokens).containsExactlyElementsOf(products.map { it.token.id })

        val tileComponents = response.layoutComponents!!.components
            .filter { it.tileWrapperComponent?.tile != null }
        assertThat(tileComponents).isNotEmpty()
        for (component in tileComponents) {
            assertThat(component.loggingData!!.componentName)
                .isEqualTo("SEARCH_PRODUCT_RESULTS_MISSIONS_RESULTS_GRID")
        }
    }

    @Test
    fun `mission search shows MISSION_PREVIOUSLY_VIEWED badge for previously clicked products`() {
        val brand = testSetupHelper.createBrand()
        val products = createProductsForBrand(brand.token, count = 2)
        val viewedProduct = products[0]
        val unviewedProduct = products[1]

        streamingFeatureStoreServiceClient.setClickedProducts(
            listOf(
                StreamingClickedProduct(
                    product = ProductForStreamingClickedProduct(productToken = viewedProduct.token.id),
                    timestamp = Timestamp(clock.currentTimeSeconds()),
                ),
            ),
        )

        insertMission(
            missionToken = "m1",
            missionSummary = "Home Decor",
            basisQueries = listOf("candles"),
            newQueries = listOf("scented candles"),
        )
        searchServiceClient.overrideProductsForQuery(
            query = "scented candles",
            filterKeys = listOf(),
            productTokens = products.map { it.token },
            productImpressionIds = products.map { impressionsRecorder.generateImpressionId() },
        )

        val response = retailerUser.getSearchPageSDUIFilteredComponents(
            query = null,
            pageNumber = 1L,
            missionToken = "m1",
        )
        clearExpectedImpressionErrors()

        val badgeTypesByToken = response.layoutComponents!!.components
            .mapNotNull { it.tileWrapperComponent?.tile?.productWithBrandInfoTile?.product }
            .associate { it.product!!.token!! to (it.badgeList?.badges?.mapNotNull { badge -> badge.type } ?: listOf()) }

        assertThat(badgeTypesByToken[viewedProduct.token.id])
            .contains(Badge.BadgeType.MISSION_PREVIOUSLY_VIEWED)
        assertThat(badgeTypesByToken[unviewedProduct.token.id])
            .doesNotContain(Badge.BadgeType.MISSION_PREVIOUSLY_VIEWED)
    }

    @Test
    fun `mission search blends products by calibrated score when toggle is on`() {
        val products = setUpTwoQueryMission()

        // Round-robin order would be p0, p2, p1, p3; calibrated scores reorder by score desc.
        overrideMissionQuery("scented candles", listOf(products[0].token, products[1].token), listOf(0.3, 0.8))
        overrideMissionQuery("ceramic vases", listOf(products[2].token, products[3].token), listOf(0.1, 0.9))

        val response = fetchMissionPage()

        assertThat(response.productTokens).containsExactly(
            products[3].token.id,
            products[1].token.id,
            products[0].token.id,
            products[2].token.id,
        )
    }

    @Test
    fun `mission search falls back to round-robin when search returns no calibrated scores`() {
        val products = setUpTwoQueryMission()

        overrideMissionQuery("scented candles", listOf(products[0].token, products[1].token))
        overrideMissionQuery("ceramic vases", listOf(products[2].token, products[3].token))

        val response = fetchMissionPage()

        assertThat(response.productTokens).containsExactly(
            products[0].token.id,
            products[2].token.id,
            products[1].token.id,
            products[3].token.id,
        )
    }

    @Test
    fun `mission search records ProductImpressions with per-query originatingDataFetchId when toggle is on`() {
        val products = setUpTwoQueryMission()

        // Each fan-out search call returns a distinct originatingDataFetchId. Each merged-grid
        // product should carry the originatingDataFetchId of the response that contributed it.
        searchServiceClient.overrideProductsForQuery(
            query = "scented candles",
            filterKeys = listOf(),
            productTokens = listOf(products[0].token, products[1].token),
            productImpressionIds = listOf(products[0], products[1]).map { impressionsRecorder.generateImpressionId() },
            originatingDataFetchId = "fetch-candles",
        )
        searchServiceClient.overrideProductsForQuery(
            query = "ceramic vases",
            filterKeys = listOf(),
            productTokens = listOf(products[2].token, products[3].token),
            productImpressionIds = listOf(products[2], products[3]).map { impressionsRecorder.generateImpressionId() },
            originatingDataFetchId = "fetch-vases",
        )

        fetchMissionPage()

        val productImpressions = impressionTester.getProductImpressions()
        val originatingDataFetchIdByProductToken = productImpressions
            .associate { it.productToken to it.originatingDataFetchId }
        assertThat(originatingDataFetchIdByProductToken).containsAllEntriesOf(
            mapOf(
                products[0].token.id to "fetch-candles",
                products[1].token.id to "fetch-candles",
                products[2].token.id to "fetch-vases",
                products[3].token.id to "fetch-vases",
            ),
        )
        assertThat(productImpressions.map { it.productSurfaceContainer })
            .allMatch { it == SEARCH_PRODUCT_RESULTS_MISSIONS_RESULTS_GRID }
        assertThat(productImpressions.map { it.containerName })
            .allMatch { it == "search_missions_grid" }

        val impressionRequest = impressionTester.getImpressionRequests().single()
        assertThat(impressionRequest.resultSetId).isNotNull()
        assertThat(impressionRequest.productSurfaceContainers)
            .isEqualTo(SEARCH_PRODUCT_RESULTS_MISSIONS_RESULTS_GRID.name)
    }

    @Test
    fun `mission search records each product's own originatingDataFetchV2Id on its ProductImpression`() {
        val products = setUpTwoQueryMission()
        val candlesOrganicHop = "nuzea72feyacqza764ue"
        val vasesAdsHop = "evf9ksrzy9aw4sn3n459"
        val vasesOrganicHop = "fpsfcxngwdfdugact89q"

        searchServiceClient.overrideProductsForQuery(
            query = "scented candles",
            filterKeys = listOf(),
            productTokens = listOf(products[0].token, products[1].token),
            productImpressionIds = listOf(products[0], products[1]).map { impressionsRecorder.generateImpressionId() },
            originatingDataFetchId = "fetch-candles",
            originatingDataFetchV2Ids = listOf(candlesOrganicHop, null),
        )
        searchServiceClient.overrideProductsForQuery(
            query = "ceramic vases",
            filterKeys = listOf(),
            productTokens = listOf(products[2].token, products[3].token),
            productImpressionIds = listOf(products[2], products[3]).map { impressionsRecorder.generateImpressionId() },
            originatingDataFetchId = "fetch-vases",
            originatingDataFetchV2Ids = listOf(vasesAdsHop, vasesOrganicHop),
        )

        fetchMissionPage()

        val productImpressions = impressionTester.getProductImpressions()
        assertThat(productImpressions.associate { it.productToken to it.originatingDataFetchV2Id })
            .containsExactlyInAnyOrderEntriesOf(
                mapOf(
                    products[0].token.id to candlesOrganicHop,
                    products[1].token.id to null,
                    products[2].token.id to vasesAdsHop,
                    products[3].token.id to vasesOrganicHop,
                ),
            )
        assertThat(productImpressions.associate { it.productToken to it.originatingDataFetchId })
            .containsExactlyInAnyOrderEntriesOf(
                mapOf(
                    products[0].token.id to "fetch-candles",
                    products[1].token.id to "fetch-candles",
                    products[2].token.id to "fetch-vases",
                    products[3].token.id to "fetch-vases",
                ),
            )
    }

    @Test
    fun `mission search records the postSlottingCandidateSetId of each product's own search call`() {
        val products = setUpTwoQueryMission()
        val candlesCandidateSetId = "kq5u8hpqx3tc4fmjdgbn"
        val vasesCandidateSetId = "w7cd2ma4fzr9xyt6heqp"

        searchServiceClient.overrideProductsForQuery(
            query = "scented candles",
            filterKeys = listOf(),
            productTokens = listOf(products[0].token, products[1].token),
            productImpressionIds = listOf(products[0], products[1]).map { impressionsRecorder.generateImpressionId() },
            postSlottingCandidateSetId = candlesCandidateSetId,
        )
        searchServiceClient.overrideProductsForQuery(
            query = "ceramic vases",
            filterKeys = listOf(),
            productTokens = listOf(products[2].token, products[3].token),
            productImpressionIds = listOf(products[2], products[3]).map { impressionsRecorder.generateImpressionId() },
            postSlottingCandidateSetId = vasesCandidateSetId,
        )

        fetchMissionPage()

        assertThat(impressionTester.getProductImpressions().associate { it.productToken to it.postSlottingCandidateSetId })
            .containsExactlyInAnyOrderEntriesOf(
                mapOf(
                    products[0].token.id to candlesCandidateSetId,
                    products[1].token.id to candlesCandidateSetId,
                    products[2].token.id to vasesCandidateSetId,
                    products[3].token.id to vasesCandidateSetId,
                ),
            )
    }

    @Test
    fun `mission search logs MissionImpressionRequest fields in impression request JSON`() {
        val products = setUpTwoQueryMission()
        overrideMissionQuery("scented candles", listOf(products[0].token, products[1].token))
        overrideMissionQuery("ceramic vases", listOf(products[2].token, products[3].token))

        fetchMissionPage()

        val impressionRequest = impressionTester.getImpressionRequests().single()
        val requestJson = gson.fromJson(impressionRequest.request, JsonObject::class.java)

        // Faire Gson uses LOWER_CASE_WITH_UNDERSCORES, so camelCase fields become snake_case in JSON.
        assertThat(requestJson["mission_request_id"].asString).isEqualTo(impressionRequest.requestId)
        assertThat(requestJson["mission_token"].asString).isEqualTo("m1")
        assertThat(requestJson["mission_summary"].asString).isEqualTo("Home Decor")
        assertThat(requestJson["queries"].asJsonArray.map { it.asString })
            .containsExactlyInAnyOrder("scented candles", "ceramic vases")
        assertThat(requestJson["referrer"].asJsonObject["referrer_type"].asString)
            .isEqualTo("SUGGESTIONS_MISSION")
        // Logged 0-based to match standard search, so CPI's web-SEARCH +1 normalization resolves
        // mission rows to the correct 1-based page number without special-casing the surface.
        assertThat(requestJson["page_number"].asLong).isEqualTo(0L)
        assertThat(requestJson["is_one_based_page_number"].asBoolean).isFalse()
    }

    @Test
    fun `mission search deduplicates products across multiple queries`() {
        val brand = testSetupHelper.createBrand()
        val allProducts = createProductsForBrand(brand.token, count = 4)
        val query1Products = allProducts.subList(0, 3) // products 0, 1, 2
        val query2Products = listOf(allProducts[1], allProducts[2], allProducts[3]) // products 1, 2, 3 (overlap)

        insertMission(
            missionToken = "m1",
            missionSummary = "Home Decor",
            basisQueries = listOf("candles", "vases"),
            newQueries = listOf("scented candles", "ceramic vases"),
        )

        searchServiceClient.overrideProductsForQuery(
            query = "scented candles",
            filterKeys = listOf(),
            productTokens = query1Products.map { it.token },
            productImpressionIds = query1Products.map { impressionsRecorder.generateImpressionId() },
        )
        searchServiceClient.overrideProductsForQuery(
            query = "ceramic vases",
            filterKeys = listOf(),
            productTokens = query2Products.map { it.token },
            productImpressionIds = query2Products.map { impressionsRecorder.generateImpressionId() },
        )

        val response = retailerUser.getSearchPageSDUIFilteredComponents(
            query = null,
            pageNumber = 1L,
            missionToken = "m1",
        )
        clearExpectedImpressionErrors()

        // All 4 unique products should appear, no duplicates
        assertThat(response.productTokens).hasSize(4)
        assertThat(response.productTokens).containsExactlyInAnyOrderElementsOf(
            allProducts.map { it.token.id },
        )
    }

    @Test
    fun `mission filters with single query returns its filter sections`() {
        insertMission(
            missionToken = "m1",
            missionSummary = "Test",
            basisQueries = listOf("q1"),
            newQueries = listOf("summer hats"),
        )

        searchServiceClient.overrideProductFilterSectionsForQuery(
            query = "summer hats",
            filterKeys = listOf(),
            response = buildFilterResponse(
                filterSections = listOf(
                    filterSection(FilterSection.FieldName.CATEGORY),
                    filterSection(FilterSection.FieldName.WHOLESALE_PRICE),
                ),
            ),
        )

        val response = retailerUser.getSearchPageSDUIFilters(missionToken = "m1")

        assertThat(response.filterSections.map { it.fieldName }).containsExactlyInAnyOrder(
            FilterSection.FieldName.CATEGORY,
            FilterSection.FieldName.WHOLESALE_PRICE,
        )
    }

    @Test
    fun `mission filters with multiple queries returns merged filters`() {
        insertMission(
            missionToken = "m1",
            missionSummary = "Test",
            basisQueries = listOf("q1"),
            newQueries = listOf("summer hats", "winter coats"),
        )

        searchServiceClient.overrideProductFilterSectionsForQuery(
            query = "summer hats",
            filterKeys = listOf(),
            response = buildFilterResponse(
                filterSections = listOf(
                    filterSection(FilterSection.FieldName.CATEGORY),
                    filterSection(FilterSection.FieldName.WHOLESALE_PRICE),
                    filterSection(FilterSection.FieldName.MAKER_VALUE),
                ),
            ),
        )
        searchServiceClient.overrideProductFilterSectionsForQuery(
            query = "winter coats",
            filterKeys = listOf(),
            response = buildFilterResponse(
                filterSections = listOf(
                    filterSection(FilterSection.FieldName.CATEGORY),
                    filterSection(FilterSection.FieldName.WHOLESALE_PRICE),
                    filterSection(FilterSection.FieldName.BRAND),
                ),
            ),
        )

        val response = retailerUser.getSearchPageSDUIFilters(missionToken = "m1")

        assertThat(response.filterSections.map { it.fieldName }).containsExactly(
            FilterSection.FieldName.CATEGORY,
            FilterSection.FieldName.WHOLESALE_PRICE,
            FilterSection.FieldName.MAKER_VALUE,
            FilterSection.FieldName.BRAND,
        )
    }

    @Test
    fun `mission filters for mission with no queries returns empty`() {
        insertMission(
            missionToken = "m1",
            missionSummary = "Test",
            basisQueries = listOf("q1"),
            newQueries = listOf(),
        )

        val response = retailerUser.getSearchPageSDUIFilters(missionToken = "m1")

        assertThat(response.filterSections).isEmpty()
    }

    @Test
    fun `mission filters for non-existent mission returns empty`() {
        val response = retailerUser.getSearchPageSDUIFilters(missionToken = "nonexistent")

        assertThat(response.filterSections).isEmpty()
    }

    @Test
    fun `mission filters forwards filterKeys to search client`() {
        insertMission(
            missionToken = "m1",
            missionSummary = "Test",
            basisQueries = listOf("q1"),
            newQueries = listOf("summer hats"),
        )

        val selectedFilterKeys = listOf("category:home-decor")

        // Register filter response for the query WITH the filterKeys
        searchServiceClient.overrideProductFilterSectionsForQuery(
            query = "summer hats",
            filterKeys = selectedFilterKeys,
            response = buildFilterResponse(
                filterSections = listOf(
                    filterSection(FilterSection.FieldName.CATEGORY),
                    filterSection(FilterSection.FieldName.WHOLESALE_PRICE),
                ),
            ),
        )

        val response = retailerUser.getSearchPageSDUIFilters(
            missionToken = "m1",
            filterKeys = selectedFilterKeys,
        )

        assertThat(response.filterSections.map { it.fieldName }).containsExactlyInAnyOrder(
            FilterSection.FieldName.CATEGORY,
            FilterSection.FieldName.WHOLESALE_PRICE,
        )
    }

    @Test
    fun `mission filters with only refinement pills are not treated as empty`() {
        insertMission(
            missionToken = "m1",
            missionSummary = "Test",
            basisQueries = listOf("q1"),
            newQueries = listOf("candles", "pottery"),
        )

        // Both queries return only refinement pills, no filter/refinement sections
        searchServiceClient.overrideProductFilterSectionsForQuery(
            query = "candles",
            filterKeys = listOf(),
            response = SearchProductFilterSectionsRpcResponse(
                refinementContainer = RefinementContainer(
                    refinementPills = listOf(
                        RefinementPill(
                            fieldName = FilterSection.FieldName.LOW_MINIMUM,
                        ),
                    ),
                ),
            ),
        )
        searchServiceClient.overrideProductFilterSectionsForQuery(
            query = "pottery",
            filterKeys = listOf(),
            response = SearchProductFilterSectionsRpcResponse(
                refinementContainer = RefinementContainer(
                    refinementPills = listOf(
                        RefinementPill(
                            fieldName = FilterSection.FieldName.LOW_MINIMUM,
                        ),
                    ),
                ),
            ),
        )

        val response = retailerUser.getSearchPageSDUIRefinements(missionToken = "m1")

        assertThat(response.bar!!.refinementPills.map { it.fieldName })
            .containsExactly(FilterSection.FieldName.LOW_MINIMUM)
    }

    @Test
    fun `mission search shows filters when filterKeys are applied even with no results`() {
        insertMission(
            missionToken = "m1",
            missionSummary = "Test",
            basisQueries = listOf("q1"),
            newQueries = listOf("niche query"),
        )

        val selectedFilterKeys = listOf("category:home-decor")

        // Return zero products for this query+filter combination
        searchServiceClient.overrideProductsForQuery(
            query = "niche query",
            filterKeys = selectedFilterKeys,
            productTokens = listOf(),
            productImpressionIds = listOf(),
        )

        val response = retailerUser.getSearchPageSDUIFilteredComponents(
            query = null,
            pageNumber = 1L,
            missionToken = "m1",
            filterKeys = selectedFilterKeys,
        )

        assertThat(response.showFilters).isTrue()
    }

    @Test
    fun `mission search uses correct mobile column spacing`() {
        settingsMutator.writeSingleValue(ProductTileSetting.MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103, false)

        val brand = testSetupHelper.createBrand()
        val products = createProductsForBrand(brand.token, count = 3)

        insertMission(
            missionToken = "m1",
            missionSummary = "Test",
            basisQueries = listOf("q1"),
            newQueries = listOf("query1"),
        )

        searchServiceClient.overrideProductsForQuery(
            query = "query1",
            filterKeys = listOf(),
            productTokens = products.map { it.token },
            productImpressionIds = products.map { impressionsRecorder.generateImpressionId() },
        )

        val response = retailerUser.getSearchPageSDUIFilteredComponents(
            query = null,
            pageNumber = 1L,
            missionToken = "m1",
        )
        clearExpectedImpressionErrors()

        val mainLayoutSpacing = response.layoutComponents?.layout?.flowLayout?.columnSpacing
        assertThat(mainLayoutSpacing?.mobileAndAbove).isEqualTo(Spacing.XS)
        assertThat(mainLayoutSpacing?.desktopAndAbove).isEqualTo(Spacing.R)
    }

    @Test
    fun `mission search forwards color filter keys to the search service`() {
        val brand = testSetupHelper.createBrand()
        val products = createProductsForBrand(brand.token, count = 1)

        insertMission(
            missionToken = "m1",
            missionSummary = "Color Test",
            basisQueries = listOf("q1"),
            newQueries = listOf("summer hats"),
        )

        // Color filter keys are what `LayoutSDUISearchPageFetcher.getMissionSearchResponse`
        // seeds into ActionScope via `ColorFilterKeys`, so `SwatchAndOptionComputer` can pick the
        // matching option when building product tiles. Swatch-output assertions are covered by
        // the unit/component tests for `SwatchAndOptionComputer`; here we verify the filter
        // forwards through the mission code path.
        val colorFilterKey = "product_attribute:ta-color-attributes-in-discovery:tv-color-attributes-in-discovery-red"
        searchServiceClient.overrideProductsForQuery(
            query = "summer hats",
            filterKeys = listOf(colorFilterKey),
            productTokens = products.map { it.token },
            productImpressionIds = products.map { impressionsRecorder.generateImpressionId() },
        )

        val response = retailerUser.getSearchPageSDUIFilteredComponents(
            query = null,
            pageNumber = 1L,
            missionToken = "m1",
            filterKeys = listOf(colorFilterKey),
        )
        clearExpectedImpressionErrors()

        assertThat(response.productTokens).containsExactlyElementsOf(products.map { it.token.id })
    }

    @Test
    fun `mission search paginates results`() {
        val brand = testSetupHelper.createBrand()
        // Test page template has pageSize=6, so 8 products should span 2 pages
        val products = createProductsForBrand(brand.token, count = 8)

        insertMission(
            missionToken = "m1",
            missionSummary = "Paginated",
            basisQueries = listOf("q1"),
            newQueries = listOf("query1"),
        )

        searchServiceClient.overrideProductsForQuery(
            query = "query1",
            filterKeys = listOf(),
            productTokens = products.map { it.token },
            productImpressionIds = products.map { impressionsRecorder.generateImpressionId() },
        )

        val page1 = retailerUser.getSearchPageSDUIFilteredComponents(
            query = null,
            pageNumber = 1L,
            missionToken = "m1",
        )
        clearExpectedImpressionErrors()

        assertThat(page1.productTokens).hasSize(6)
        assertThat(page1.paginationData!!.pageNumber).isEqualTo(1L)
        assertThat(page1.paginationData!!.pageSize).isEqualTo(6L)
        assertThat(page1.paginationData!!.pageCount).isEqualTo(2L)
        assertThat(page1.paginationData!!.totalResults).isEqualTo(8L)

        val page2 = retailerUser.getSearchPageSDUIFilteredComponents(
            query = null,
            pageNumber = 2L,
            missionToken = "m1",
        )
        clearExpectedImpressionErrors()

        assertThat(page2.productTokens).hasSize(2)
        assertThat(page2.paginationData!!.pageNumber).isEqualTo(2L)
        assertThat(page2.paginationData!!.pageSize).isEqualTo(6L)
        assertThat(page2.paginationData!!.pageCount).isEqualTo(2L)
        assertThat(page2.paginationData!!.totalResults).isEqualTo(8L)
    }

    private fun setUpTwoQueryMission(): List<ProductEvent> = run {
        val brand = testSetupHelper.createBrand()
        val products = createProductsForBrand(brand.token, count = 4)
        insertMission(
            missionToken = "m1",
            missionSummary = "Home Decor",
            basisQueries = listOf("candles", "vases"),
            newQueries = listOf("scented candles", "ceramic vases"),
        )
        products
    }

    private fun overrideMissionQuery(
        query: String,
        productTokens: List<Token<PRODUCT>>,
        scores: List<Double> = listOf(),
    ) {
        searchServiceClient.overrideProductsForQuery(
            query = query,
            filterKeys = listOf(),
            productTokens = productTokens,
            productImpressionIds = productTokens.map { impressionsRecorder.generateImpressionId() },
            calibratedRankingScores = if (scores.isEmpty()) {
                mapOf()
            } else {
                productTokens.zip(scores).associate { (token, score) -> token.id to score }
            },
        )
    }

    private fun fetchMissionPage(): GetSearchPageSDUIFilteredComponentsResponse {
        val response = retailerUser.getSearchPageSDUIFilteredComponents(
            query = null,
            pageNumber = 1L,
            missionToken = "m1",
        )
        clearExpectedImpressionErrors()
        return response
    }

    private fun createProductsForBrand(brandToken: Token<BRAND>, count: Int): List<ProductEvent> =
        (1..count).map { i ->
            testSetupHelper.createProductForBrand(
                brandToken = brandToken,
                images = listOf(
                    testSetupHelper.createImage(
                        imagePath = "product_$i.jpg",
                        width = 500L,
                        height = 500L,
                        type = Image.Type.PRODUCT,
                    ),
                ),
            )
        }

    /**
     * Mission search generates internal request/impression IDs that don't align with the test
     * impression recorder, producing expected "No product impression was recorded" errors.
     */
    private fun clearExpectedImpressionErrors() {
        TestErrorAppender.removeMessagesContaining(
            "No product impression was recorded for product with impression ID",
        )
    }

    private fun buildFilterResponse(
        filterSections: List<FilterSection> = listOf(),
    ): SearchProductFilterSectionsRpcResponse = SearchProductFilterSectionsRpcResponse(
        refinementContainer = RefinementContainer(
            filterSections = filterSections,
        ),
    )

    private fun filterSection(fieldName: FilterSection.FieldName): FilterSection = FilterSection(
        fieldName = fieldName,
        displayName = fieldName.name,
        selectionType = FilterSection.SelectionType.MULTIPLE,
    )

    private fun insertMission(
        missionToken: String,
        missionSummary: String,
        basisQueries: List<String>,
        newQueries: List<String>,
    ) {
        val retailerToken = retailerUser.token
        dataProviderTester.insertIntoDynamo(
            dataProvider = missionsDynamoProvider,
            keyToValue = mapOf(
                retailerToken to listOf(
                    SearchMission(
                        missionToken = missionToken,
                        missionSummary = missionSummary,
                        productToken = "",
                        basisQueries = basisQueries,
                        newQueries = newQueries,
                    ),
                ),
            ),
        )
    }

    private fun insertSentEmailCandidate(
        missionToken: String,
        newQueries: List<String>,
    ) {
        val now = clock.currentInstant()
        val candidate = SearchMissionEmailCandidate(
            retailerToken = retailerUser.token,
            missionToken = missionToken,
            missionSummary = "Summer Essentials",
            basisQueries = listOf("sunglasses"),
            newQueries = newQueries,
            productTokens = listOf(),
            computedAt = now.minus(Duration.ofDays(10)),
            status = SearchMissionEmailCandidate.Status.SENT,
            sentAt = now.minus(Duration.ofDays(10)),
            expirationAfter = now.plus(Duration.ofDays(20)),
        )
        dataProviderTester.insertIntoDynamo(
            dataProvider = emailCandidatesDynamoProvider,
            keyToValue = mapOf((retailerUser.token to missionToken) to candidate),
        )
    }
}
