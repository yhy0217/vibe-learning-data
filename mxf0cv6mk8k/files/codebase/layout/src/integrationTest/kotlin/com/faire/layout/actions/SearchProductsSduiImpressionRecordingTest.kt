package com.faire.layout.actions

import com.faire.app.AppHeaders
import com.faire.common.filterNotNullKeys
import com.faire.common.fromJson
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.session.RequestInformation
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.core.time.TestClock
import com.faire.events.ImpressionTester
import com.faire.events.ImpressionsRecorder
import com.faire.events.ResultSetIdHasher
import com.faire.layout.MembershipTestUtils
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.layout_template.TestSearchPageTemplate
import com.faire.layout.page_template.PageTemplates
import com.faire.layout.users.AnonymousUserTester
import com.faire.layout.users.RetailerUserTester
import com.faire.proto.data.BadgesForProductImpressions
import com.faire.proto.data.FilterOption
import com.faire.proto.data.FilterSection
import com.faire.proto.data.FreeShippingInformation.FreeShippingReason
import com.faire.proto.data.ProcessQueryTextResponse
import com.faire.proto.data.ProcessedQueryTexts
import com.faire.proto.data.Product
import com.faire.proto.data.QueryProductsV2WithLeanTileResponse.OrganicRelevanceClassification
import com.faire.proto.data.RefinementContainer
import com.faire.proto.data.SearchInputType
import com.faire.proto.data.SearchProductFilterSectionsRpcResponse
import com.faire.proto.data.SearchRequestReferrer
import com.faire.proto.languages.Language
import com.faire.proto.logging.ProductContainerVariant.PRODUCT_CONTAINER_VARIANT_EMPTY
import com.faire.proto.logging.ProductSurfaceContainer.SEARCH_PRODUCT_RESULTS_IRRELEVANCE_CAROUSEL
import com.faire.proto.logging.ProductSurfaceContainer.SEARCH_PRODUCT_RESULTS_PRIMARY_RESULTS
import com.faire.proto.logging.ProductSurfaceContainer.SEARCH_PRODUCT_RESULTS_SUGGESTED_BRAND_PRODUCTS
import com.faire.retailers.insider.MembershipEligibility
import com.faire.search.QueryProductsRequestData
import com.faire.search.TestSearchServiceClient
import com.faire.search.TestSearchServiceClient.TestQueryProduct
import com.faire.search.options.MakerValueOption
import com.google.gson.Gson
import com.google.inject.Provides
import com.google.inject.util.Modules
import jakarta.inject.Inject
import jakarta.inject.Named
import jakarta.inject.Singleton
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

@Suppress("LargeClass")
@MiskTest(startService = true)
@TagProductArea(ProductArea.SEARCH)
internal class SearchProductsSduiImpressionRecordingTest {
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
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var gson: Gson

    @Inject
    private lateinit var impressionsRecorder: ImpressionsRecorder

    @Inject
    private lateinit var impressionTester: ImpressionTester

    @Inject
    private lateinit var resultSetIdHasher: ResultSetIdHasher

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var searchServiceClient: TestSearchServiceClient

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var anonymousUserTesterFactory: AnonymousUserTester.Factory

    @Inject
    private lateinit var membershipTestUtils: MembershipTestUtils

    @Test
    fun `search page sdui filters endpoint does not record impressions`() {
        val retailerUser = retailerUserTesterFactory.create()
        val baseOptions = listOf(
            FilterOption(
                key = "${MakerValueOption.OPTION_KEY_PREFIX}hand_made",
                displayName = "Handmade",
                resultsCount = 1,
            ),
            FilterOption(
                key = "${MakerValueOption.OPTION_KEY_PREFIX}eco_friendly",
                displayName = "Eco-friendly",
                resultsCount = 1,
            ),
        )
        val expectedDateTime = DateTime(2025, 1, 1, 0, 0)
        clock.setNow(expectedDateTime)
        val filterSections = listOf(
            FilterSection(
                options = baseOptions.toList(),
                fieldName = FilterSection.FieldName.MAKER_VALUE,
                displayName = "Maker Value",
            ),
        )
        searchServiceClient.overrideProductFilterSectionsForQuery(
            query = "filters",
            filterKeys = listOf(),
            response = SearchProductFilterSectionsRpcResponse(
                totalProductsCount = 998,
                refinementContainer = RefinementContainer(
                    refinementPills = listOf(),
                    filterSections = filterSections,
                ),
            ),
        )

        actionScopedRequestInformationProvider.withPerfDarkReadHeader {
            retailerUser.getSearchPageSDUIFilters(
                query = "filters",
                filterKeys = listOf(),
            )
        }
        assertThat(impressionTester.getImpressionRequests()).isEmpty()
        assertThat(impressionTester.getImpressionRequestFilterRequestFilters()).isEmpty()

        retailerUser.getSearchPageSDUIFilters(
            query = "filters",
            filterKeys = listOf(),
        )
        assertThat(impressionTester.getImpressionRequests()).isEmpty()
        assertThat(impressionTester.getImpressionRequestFilterRequestFilters()).isEmpty()
    }

    @Test
    fun `search page sdui filters endpoint does not record impressions for logged out users`() {
        val anonymousUserTester = anonymousUserTesterFactory.create()
        val baseOptions = listOf(
            FilterOption(
                key = "${MakerValueOption.OPTION_KEY_PREFIX}hand_made",
                displayName = "Handmade",
                resultsCount = 1,
            ),
            FilterOption(
                key = "${MakerValueOption.OPTION_KEY_PREFIX}eco_friendly",
                displayName = "Eco-friendly",
                resultsCount = 1,
            ),
        )
        val expectedDateTime = DateTime(2025, 1, 1, 0, 0)
        clock.setNow(expectedDateTime)
        val filterSections = listOf(
            FilterSection(
                options = baseOptions.toList(),
                fieldName = FilterSection.FieldName.MAKER_VALUE,
                displayName = "Maker Value",
            ),
        )
        searchServiceClient.overrideProductFilterSectionsForQuery(
            query = "filters",
            filterKeys = listOf(),
            response = SearchProductFilterSectionsRpcResponse(
                totalProductsCount = 998,
                refinementContainer = RefinementContainer(
                    refinementPills = listOf(),
                    filterSections = filterSections,
                ),
            ),
        )

        actionScopedRequestInformationProvider.withPerfDarkReadHeader {
            anonymousUserTester.getSearchPageSDUIFilters(
                query = "filters",
                filterKeys = listOf(),
            )
        }
        assertThat(impressionTester.getImpressionRequests()).isEmpty()
        assertThat(impressionTester.getImpressionRequestFilterRequestFilters()).isEmpty()

        anonymousUserTester.getSearchPageSDUIFilters(
            query = "filters",
            filterKeys = listOf(),
        )
        assertThat(impressionTester.getImpressionRequests()).isEmpty()
        assertThat(impressionTester.getImpressionRequestFilterRequestFilters()).isEmpty()
    }

    @Test
    fun `search page records product tile impressions and impression requests - logged in web`() {
        val retailerUser = retailerUserTesterFactory.create()
        val brand = testSetupHelper.createBrand(initialProductCount = 0)

        membershipTestUtils.enrollInInsider(retailerUser.token, MembershipEligibility.NAM_V3_1999)
        testSetupHelper.addInsiderBenefitsForRetailer(
            retailerToken = retailerUser.token,
            brandToken = brand.token,
            freeShippingReason = FreeShippingReason.FAIRE_DIRECT_FREE_SHIPPING,
        )

        val products = List(7) { testSetupHelper.createProductForBrand(brandToken = brand.token) }
        val mainGridImpressionIds = products.map { impressionsRecorder.generateImpressionId() }
        val irrelevantProduct = testSetupHelper.createProductForBrand(brandToken = brand.token)
        val irrelevantTestQueryProduct = TestQueryProduct(
            token = irrelevantProduct.token,
            impressionId = impressionsRecorder.generateImpressionId(),
        )
        val brandSearchProduct = testSetupHelper.createProductForBrand(brandToken = brand.token)
        val brandSearchTestQueryProduct = TestQueryProduct(
            token = brandSearchProduct.token,
            impressionId = impressionsRecorder.generateImpressionId(),
        )

        searchServiceClient.overrideProductsForQuery(
            query = "query_placeholder",
            filterKeys = listOf("inferred_key", "filter_key"),
            productTokens = products.map { it.token },
            productImpressionIds = mainGridImpressionIds,
            irrelevantProducts = listOf(irrelevantTestQueryProduct),
            organicRelevanceClassification = OrganicRelevanceClassification.HIGH,
            brandSearchProducts = listOf(brandSearchTestQueryProduct),
        )

        searchServiceClient.overrideProcessQueryTextInferredFilterKeys(
            query = "query_placeholder",
            inferredFilterKeys = listOf("inferred_key"),
        )

        // do not record impression for dark reads
        actionScopedRequestInformationProvider.withPerfDarkReadHeader {
            retailerUser.getSearchPageSDUIFilteredComponents(
                query = "query_placeholder",
                filterKeys = listOf("filter_key"),
                pageNumber = 1L,
                containerName = SEARCH_PRODUCT_RESULTS_PRIMARY_RESULTS.name,
            )
        }
        assertThat(impressionTester.getImpressionRequests()).isEmpty()
        assertThat(impressionTester.getProductImpressions()).isEmpty()
        assertThat(impressionTester.getBrandImpressions()).isEmpty()

        val pageOneRequestId = retailerUser.getSearchPageSDUIFilteredComponents(
            query = "query_placeholder",
            filterKeys = listOf("filter_key"),
            pageNumber = 1L,
            enableBrandOffFaireQueryRewrite = true,
            containerName = SEARCH_PRODUCT_RESULTS_PRIMARY_RESULTS.name,
        ).requestId!!

        with(impressionTester.getImpressionRequests().single()) {
            assertThat(gson.fromJson<QueryProductsRequestData>(this.request)).isEqualTo(
                QueryProductsRequestData(
                    query = "query_placeholder",
                    pageNumber = 0,
                    pageSize = 6,
                    filterKeys = listOf("inferred_key", "filter_key"),
                    doQuerySpellCheck = true,
                    isOneBasedPageNumber = false,
                    returnRetrievalAndRankingDebugInfo = false,
                    enableBrandOffFaireQueryRewrite = true,
                    referrer = SearchRequestReferrer(
                        referrerType = SearchRequestReferrer.SearchRequestReferrerType.NONE,
                    ),
                    rawUserQueryText = "query_placeholder",
                ),
            )

            assertThat(requestId).isEqualTo(pageOneRequestId)
            assertThat(retailerToken).isEqualTo(retailerUser.token.id)
            assertThat(userSessionId).isNotNull()
            assertThat(path).isEqualTo("/api/search/query-products/from-inventory/false/query/query_placeholder")
            assertThat(cachedRequestId).isNull()
            val expectedContainers = listOf(SEARCH_PRODUCT_RESULTS_PRIMARY_RESULTS, SEARCH_PRODUCT_RESULTS_IRRELEVANCE_CAROUSEL, SEARCH_PRODUCT_RESULTS_SUGGESTED_BRAND_PRODUCTS).joinToString(", ")
            assertThat(productSurfaceContainers).isEqualTo(expectedContainers)
            val expectedContainerVariants = listOf(PRODUCT_CONTAINER_VARIANT_EMPTY, PRODUCT_CONTAINER_VARIANT_EMPTY, PRODUCT_CONTAINER_VARIANT_EMPTY).joinToString(", ")
            assertThat(productContainerVariants).isEqualTo(expectedContainerVariants)
            assertThat(brandSurfaceContainers).isNullOrEmpty()
            assertThat(brandContainerVariants).isNullOrEmpty()
        }

        assertThat(impressionTester.getBrandImpressions()).isEmpty()

        val productImpressionByContainer = impressionTester.getProductImpressions()
            .groupBy { it.containerName }
            .filterNotNullKeys()

        with(productImpressionByContainer.getValue(SEARCH_PRODUCT_RESULTS_PRIMARY_RESULTS.name)) {
            assertThat(map { it.requestId }).allMatch { it == pageOneRequestId }
            assertThat(map { it.impressionId }).containsExactlyElementsOf(mainGridImpressionIds.take(6))
            assertThat(map { it.productToken }).containsExactlyInAnyOrderElementsOf(products.take(6).map { it.token.id })
            assertThat(map { it.path })
                .allMatch { it == "/api/search/query-products/from-inventory/false/query/query_placeholder" }
            assertThat(map { gson.fromJson<BadgesForProductImpressions>(it.badgesJson) }).allSatisfy { impression ->
                assertThat(impression.badges).isEmpty()
                assertThat(impression.insiderFreeShipping).isTrue()
                assertThat(impression.insiderThreshold).isNull()
                assertThat(impression.insiderThresholdFreeShipping).isFalse()
                assertThat(impression.insiderNoThresholdFreeShipping).isTrue()
                assertThat(impression.insiderOpeningOrderDiscountBps).isNull()
            }
            assertThat(map { it.promotedBy }).allMatch { it.isEmpty() }
            assertThat(map { it.imageToken }).containsExactlyElementsOf(products.take(6).map { it.images.single().token!! })
            assertThat(map { it.cachedRequestId }).allMatch { it == null }
            assertThat(map { it.productSurfaceContainer })
                .allMatch { it == SEARCH_PRODUCT_RESULTS_PRIMARY_RESULTS }
            assertThat(map { it.productContainerVariant })
                .allMatch { it == PRODUCT_CONTAINER_VARIANT_EMPTY }
        }

        with(productImpressionByContainer.getValue("irrelevance_carousel").single()) {
            assertThat(requestId).isEqualTo(pageOneRequestId)
            assertThat(productToken).isEqualTo(irrelevantProduct.token.id)
            assertThat(impressionId).isEqualTo(irrelevantTestQueryProduct.impressionId)
            assertThat(path).isEqualTo("/api/search/query-products/from-inventory/false/query/query_placeholder")
            val badgesForProductImpressions = gson.fromJson<BadgesForProductImpressions>(badgesJson)
            assertThat(badgesForProductImpressions.badges).isEmpty()
            assertThat(badgesForProductImpressions.insiderFreeShipping).isTrue()
            assertThat(badgesForProductImpressions.insiderThreshold).isNull()
            assertThat(badgesForProductImpressions.insiderThresholdFreeShipping).isFalse()
            assertThat(badgesForProductImpressions.insiderNoThresholdFreeShipping).isTrue()
            assertThat(badgesForProductImpressions.insiderOpeningOrderDiscountBps).isNull()
            assertThat(promotedBy).isEmpty()
            assertThat(imageToken).isEqualTo(irrelevantProduct.images.single().token!!)
            assertThat(cachedRequestId).isNull()
            assertThat(productSurfaceContainer).isEqualTo(SEARCH_PRODUCT_RESULTS_IRRELEVANCE_CAROUSEL)
            assertThat(productContainerVariant).isEqualTo(PRODUCT_CONTAINER_VARIANT_EMPTY)
        }

        with(productImpressionByContainer.getValue("brand_search_carousel").single()) {
            assertThat(requestId).isEqualTo(pageOneRequestId)
            assertThat(productToken).isEqualTo(brandSearchProduct.token.id)
            assertThat(impressionId).isEqualTo(brandSearchTestQueryProduct.impressionId)
            assertThat(path).isEqualTo("/api/search/query-products/from-inventory/false/query/query_placeholder")
            val badgesForProductImpressions = gson.fromJson<BadgesForProductImpressions>(badgesJson)
            assertThat(badgesForProductImpressions.badges).isEmpty()
            assertThat(badgesForProductImpressions.insiderFreeShipping).isTrue()
            assertThat(badgesForProductImpressions.insiderThreshold).isNull()
            assertThat(badgesForProductImpressions.insiderThresholdFreeShipping).isFalse()
            assertThat(badgesForProductImpressions.insiderNoThresholdFreeShipping).isTrue()
            assertThat(badgesForProductImpressions.insiderOpeningOrderDiscountBps).isNull()
            assertThat(promotedBy).isEmpty()
            assertThat(imageToken).isEqualTo(brandSearchProduct.images.single().token!!)
            assertThat(cachedRequestId).isNull()
            assertThat(productSurfaceContainer).isEqualTo(SEARCH_PRODUCT_RESULTS_SUGGESTED_BRAND_PRODUCTS)
            assertThat(productContainerVariant).isEqualTo(PRODUCT_CONTAINER_VARIANT_EMPTY)
        }

        /**
         * Irrelevance carousel will not be shown on page 2, we simplify the test by not returning irrelevant products
         * from search
         * @see com.faire.search.searcher.productsearch.IrrelevanceCarouselProductResultSegmenter
         * .updateResponseDataWithSegmentedProductsFromCache
         *
         * If brand search products are not empty, do not record impressions.
         */
        searchServiceClient.overrideProductsForQuery(
            query = "query_placeholder",
            filterKeys = listOf("inferred_key"),
            productTokens = products.map { it.token },
            productImpressionIds = mainGridImpressionIds,
            productPromotedBy = listOf(
                listOf(),
                listOf(),
                listOf(),
                listOf(),
                listOf(),
                listOf(),
                listOf(Product.PromotedType.ADS),
            ),
        )

        testSetupHelper.addInsiderBenefitsForRetailer(
            retailerToken = retailerUser.token,
            brandToken = brand.token,
            freeShippingReason = null,
        )

        val pageTwoRequestId = retailerUser.getSearchPageSDUIFilteredComponents(
            query = "query_placeholder",
            filterKeys = listOf(),
            pageNumber = 2L,
            containerName = "search_page_two",
        ).requestId!!

        with(impressionTester.getImpressionRequests().single()) {
            assertThat(gson.fromJson<QueryProductsRequestData>(this.request)).isEqualTo(
                QueryProductsRequestData(
                    query = "query_placeholder",
                    pageNumber = 1,
                    pageSize = 6,
                    filterKeys = listOf("inferred_key"),
                    doQuerySpellCheck = true,
                    inputType = SearchInputType.SEARCH_INPUT_TYPE_TEXT,
                    isOneBasedPageNumber = false,
                    returnRetrievalAndRankingDebugInfo = false,
                    enableBrandOffFaireQueryRewrite = false,
                    referrer = SearchRequestReferrer(
                        referrerType = SearchRequestReferrer.SearchRequestReferrerType.NONE,
                    ),
                    rawUserQueryText = "query_placeholder",
                ),
            )

            assertThat(requestId).isEqualTo(pageTwoRequestId)
            assertThat(retailerToken).isEqualTo(retailerUser.token.id)
            assertThat(userSessionId).isNotNull()
            assertThat(path).isEqualTo("/api/search/query-products/from-inventory/false/query/query_placeholder")
            assertThat(cachedRequestId).isNull()
            val expectedContainers = listOf(SEARCH_PRODUCT_RESULTS_PRIMARY_RESULTS, SEARCH_PRODUCT_RESULTS_IRRELEVANCE_CAROUSEL, SEARCH_PRODUCT_RESULTS_SUGGESTED_BRAND_PRODUCTS).joinToString(", ")
            assertThat(productSurfaceContainers).isEqualTo(expectedContainers)
            val expectedContainerVariants = listOf(PRODUCT_CONTAINER_VARIANT_EMPTY, PRODUCT_CONTAINER_VARIANT_EMPTY, PRODUCT_CONTAINER_VARIANT_EMPTY).joinToString(", ")
            assertThat(productContainerVariants).isEqualTo(expectedContainerVariants)
            assertThat(brandSurfaceContainers).isNullOrEmpty()
            assertThat(brandContainerVariants).isNullOrEmpty()
        }

        assertThat(impressionTester.getBrandImpressions()).isEmpty()

        // irrelevant carousel is not shown on page
        with(impressionTester.getProductImpressions().single()) {
            assertThat(containerName).isEqualTo("search_page_two")

            assertThat(requestId).isEqualTo(pageTwoRequestId)
            assertThat(productToken).isEqualTo(products.last().token.id)
            assertThat(impressionId).isEqualTo(mainGridImpressionIds.last())
            assertThat(path).isEqualTo("/api/search/query-products/from-inventory/false/query/query_placeholder")
            val badgesForProductImpressions = gson.fromJson<BadgesForProductImpressions>(badgesJson)
            assertThat(badgesForProductImpressions.badges).isEmpty()
            assertThat(badgesForProductImpressions.insiderFreeShipping).isTrue()
            assertThat(badgesForProductImpressions.insiderThreshold).isNull()
            assertThat(badgesForProductImpressions.insiderThresholdFreeShipping).isFalse()
            assertThat(badgesForProductImpressions.insiderNoThresholdFreeShipping).isTrue()
            assertThat(badgesForProductImpressions.insiderOpeningOrderDiscountBps).isNull()
            assertThat(promotedBy).containsExactly(Product.PromotedType.ADS)
            assertThat(imageToken).isEqualTo(products.last().images.single().token!!)
            assertThat(cachedRequestId).isNull()
            assertThat(productSurfaceContainer).isEqualTo(SEARCH_PRODUCT_RESULTS_PRIMARY_RESULTS)
            assertThat(productContainerVariant).isEqualTo(PRODUCT_CONTAINER_VARIANT_EMPTY)
        }
    }

    @Test
    fun `search page records product tile impressions and impression requests - mobile app`() {
        val retailerUser = retailerUserTesterFactory.create()
        val brand = testSetupHelper.createBrand(initialProductCount = 0)

        membershipTestUtils.enrollInInsider(retailerUser.token, MembershipEligibility.NAM_V3_1999)
        testSetupHelper.addInsiderBenefitsForRetailer(
            retailerToken = retailerUser.token,
            brandToken = brand.token,
            freeShippingReason = FreeShippingReason.FAIRE_DIRECT_FREE_SHIPPING,
        )

        val products = List(11) { testSetupHelper.createProductForBrand(brandToken = brand.token) }
        val mainGridImpressionIds = products.map { impressionsRecorder.generateImpressionId() }

        searchServiceClient.overrideProductsForQuery(
            query = "query_placeholder",
            filterKeys = listOf("inferred_key", "filter_key"),
            productTokens = products.map { it.token },
            productImpressionIds = mainGridImpressionIds,
        )

        searchServiceClient.overrideProcessQueryTextInferredFilterKeys(
            query = "query_placeholder",
            inferredFilterKeys = listOf("inferred_key"),
        )

        // do not record impression for dark reads
        actionScopedRequestInformationProvider.withRequestInformationOverride(
            headers = mapOf(
                RequestInformation.PERF_DARK_READ_HEADER to "DEFAULT",
                AppHeaders.APP_OS to "iOS",
            ),
        ) {
            retailerUser.getSearchPageSDUIFilteredComponents(
                query = "query_placeholder",
                filterKeys = listOf("filter_key"),
                pageNumber = 1L,
            )
        }
        assertThat(impressionTester.getImpressionRequests()).isEmpty()
        assertThat(impressionTester.getProductImpressions()).isEmpty()
        assertThat(impressionTester.getBrandImpressions()).isEmpty()

        val pageOneRequestId = actionScopedRequestInformationProvider.asMobileClient {
            retailerUser.getSearchPageSDUIFilteredComponents(
                query = "query_placeholder",
                filterKeys = listOf("filter_key"),
                pageNumber = 1L,
                enableBrandOffFaireQueryRewrite = true,
                containerName = SEARCH_PRODUCT_RESULTS_PRIMARY_RESULTS.name,
            ).requestId!!
        }

        with(impressionTester.getImpressionRequests().single()) {
            assertThat(gson.fromJson<QueryProductsRequestData>(this.request)).isEqualTo(
                QueryProductsRequestData(
                    query = "query_placeholder",
                    pageNumber = 1,
                    pageSize = 10,
                    filterKeys = listOf("inferred_key", "filter_key"),
                    doQuerySpellCheck = true,
                    isOneBasedPageNumber = true,
                    returnRetrievalAndRankingDebugInfo = false,
                    enableBrandOffFaireQueryRewrite = true,
                    referrer = SearchRequestReferrer(
                        referrerType = SearchRequestReferrer.SearchRequestReferrerType.NONE,
                    ),
                    rawUserQueryText = "query_placeholder",
                ),
            )

            assertThat(requestId).isEqualTo(pageOneRequestId)
            assertThat(retailerToken).isEqualTo(retailerUser.token.id)
            assertThat(userSessionId).isNotNull()
            assertThat(path).isEqualTo("/api/search/query-products/from-inventory/false/query/query_placeholder")
            assertThat(cachedRequestId).isNull()
            val expectedContainers = listOf(SEARCH_PRODUCT_RESULTS_PRIMARY_RESULTS, SEARCH_PRODUCT_RESULTS_IRRELEVANCE_CAROUSEL, SEARCH_PRODUCT_RESULTS_SUGGESTED_BRAND_PRODUCTS).joinToString(", ")
            assertThat(productSurfaceContainers).isEqualTo(expectedContainers)
            val expectedContainerVariants = listOf(PRODUCT_CONTAINER_VARIANT_EMPTY, PRODUCT_CONTAINER_VARIANT_EMPTY, PRODUCT_CONTAINER_VARIANT_EMPTY).joinToString(", ")
            assertThat(productContainerVariants).isEqualTo(expectedContainerVariants)
            assertThat(brandSurfaceContainers).isNullOrEmpty()
            assertThat(brandContainerVariants).isNullOrEmpty()
        }

        assertThat(impressionTester.getBrandImpressions()).isEmpty()

        val productImpressionByContainer = impressionTester.getProductImpressions()
            .groupBy { it.containerName }
            .filterNotNullKeys()

        with(productImpressionByContainer.getValue(SEARCH_PRODUCT_RESULTS_PRIMARY_RESULTS.name)) {
            assertThat(map { it.requestId }).allMatch { it == pageOneRequestId }
            assertThat(map { it.impressionId }).containsExactlyElementsOf(mainGridImpressionIds.take(10))
            assertThat(map { it.productToken }).containsExactlyInAnyOrderElementsOf(products.take(10).map { it.token.id })
            assertThat(map { it.path })
                .allMatch { it == "/api/search/query-products/from-inventory/false/query/query_placeholder" }
            assertThat(map { gson.fromJson<BadgesForProductImpressions>(it.badgesJson) }).allSatisfy { impression ->
                assertThat(impression.badges).isEmpty()
                assertThat(impression.insiderFreeShipping).isTrue()
                assertThat(impression.insiderThreshold).isNull()
                assertThat(impression.insiderThresholdFreeShipping).isFalse()
                assertThat(impression.insiderNoThresholdFreeShipping).isTrue()
                assertThat(impression.insiderOpeningOrderDiscountBps).isNull()
            }
            assertThat(map { it.promotedBy }).allMatch { it.isEmpty() }
            assertThat(map { it.imageToken }).containsExactlyElementsOf(products.take(10).map { it.images.single().token!! })
            assertThat(map { it.cachedRequestId }).allMatch { it == null }
            assertThat(map { it.productSurfaceContainer })
                .allMatch { it == SEARCH_PRODUCT_RESULTS_PRIMARY_RESULTS }
            assertThat(map { it.productContainerVariant })
                .allMatch { it == PRODUCT_CONTAINER_VARIANT_EMPTY }
        }

        searchServiceClient.overrideProductsForQuery(
            query = "query_placeholder",
            filterKeys = listOf("inferred_key"),
            productTokens = products.map { it.token },
            productImpressionIds = mainGridImpressionIds,
            productPromotedBy = listOf(
                listOf(),
                listOf(),
                listOf(),
                listOf(),
                listOf(),
                listOf(),
                listOf(),
                listOf(),
                listOf(),
                listOf(),
                listOf(Product.PromotedType.ADS),
            ),
        )

        testSetupHelper.addInsiderBenefitsForRetailer(
            retailerToken = retailerUser.token,
            brandToken = brand.token,
            freeShippingReason = null,
        )

        val pageTwoRequestId = actionScopedRequestInformationProvider.asMobileClient {
            retailerUser.getSearchPageSDUIFilteredComponents(
                query = "query_placeholder",
                filterKeys = listOf(),
                pageNumber = 2L,
                containerName = "search_page_two",
            ).requestId!!
        }

        with(impressionTester.getImpressionRequests().single()) {
            assertThat(gson.fromJson<QueryProductsRequestData>(this.request)).isEqualTo(
                QueryProductsRequestData(
                    query = "query_placeholder",
                    pageNumber = 2,
                    pageSize = 10,
                    filterKeys = listOf("inferred_key"),
                    doQuerySpellCheck = true,
                    inputType = SearchInputType.SEARCH_INPUT_TYPE_TEXT,
                    isOneBasedPageNumber = true,
                    returnRetrievalAndRankingDebugInfo = false,
                    enableBrandOffFaireQueryRewrite = false,
                    referrer = SearchRequestReferrer(
                        referrerType = SearchRequestReferrer.SearchRequestReferrerType.NONE,
                    ),
                    rawUserQueryText = "query_placeholder",
                ),
            )

            assertThat(requestId).isEqualTo(pageTwoRequestId)
            assertThat(retailerToken).isEqualTo(retailerUser.token.id)
            assertThat(userSessionId).isNotNull()
            assertThat(path).isEqualTo("/api/search/query-products/from-inventory/false/query/query_placeholder")
            assertThat(cachedRequestId).isNull()
            val expectedContainers = listOf(SEARCH_PRODUCT_RESULTS_PRIMARY_RESULTS, SEARCH_PRODUCT_RESULTS_IRRELEVANCE_CAROUSEL, SEARCH_PRODUCT_RESULTS_SUGGESTED_BRAND_PRODUCTS).joinToString(", ")
            assertThat(productSurfaceContainers).isEqualTo(expectedContainers)
            val expectedContainerVariants = listOf(PRODUCT_CONTAINER_VARIANT_EMPTY, PRODUCT_CONTAINER_VARIANT_EMPTY, PRODUCT_CONTAINER_VARIANT_EMPTY).joinToString(", ")
            assertThat(productContainerVariants).isEqualTo(expectedContainerVariants)
            assertThat(brandSurfaceContainers).isNullOrEmpty()
            assertThat(brandContainerVariants).isNullOrEmpty()
        }

        with(impressionTester.getProductImpressions().single()) {
            assertThat(containerName).isEqualTo("search_page_two")

            assertThat(requestId).isEqualTo(pageTwoRequestId)
            assertThat(productToken).isEqualTo(products.last().token.id)
            assertThat(impressionId).isEqualTo(mainGridImpressionIds.last())
            assertThat(path).isEqualTo("/api/search/query-products/from-inventory/false/query/query_placeholder")
            val badgesForProductImpressions = gson.fromJson<BadgesForProductImpressions>(badgesJson)
            assertThat(badgesForProductImpressions.badges).isEmpty()
            assertThat(badgesForProductImpressions.insiderFreeShipping).isTrue()
            assertThat(badgesForProductImpressions.insiderThreshold).isNull()
            assertThat(badgesForProductImpressions.insiderThresholdFreeShipping).isFalse()
            assertThat(badgesForProductImpressions.insiderNoThresholdFreeShipping).isTrue()
            assertThat(badgesForProductImpressions.insiderOpeningOrderDiscountBps).isNull()
            assertThat(promotedBy).containsExactly(Product.PromotedType.ADS)
            assertThat(imageToken).isEqualTo(products.last().images.single().token!!)
            assertThat(cachedRequestId).isNull()
            assertThat(productSurfaceContainer).isEqualTo(SEARCH_PRODUCT_RESULTS_PRIMARY_RESULTS)
            assertThat(productContainerVariant).isEqualTo(PRODUCT_CONTAINER_VARIANT_EMPTY)
        }
    }

    @Test
    fun `search page records product search cache impression - logged in web`() {
        val retailerUser = retailerUserTesterFactory.create()
        val brand = testSetupHelper.createBrand(initialProductCount = 0)
        val product = testSetupHelper.createProductForBrand(brandToken = brand.token)
        val mainGridImpressionId = impressionsRecorder.generateImpressionId()

        searchServiceClient.overrideProductsForQuery(
            query = "query_placeholder",
            filterKeys = listOf(),
            productTokens = listOf(product.token),
            productImpressionIds = listOf(mainGridImpressionId),
            cachedRequestId = "cached_request_id",
            originatingDataFetchId = "originating_data_fetch_id",
        )

        val expectedRequestId = retailerUser.getSearchPageSDUIFilteredComponents(
            query = "query_placeholder",
            filterKeys = listOf(),
            pageNumber = 1L,
            enableBrandOffFaireQueryRewrite = true,
            containerName = SEARCH_PRODUCT_RESULTS_PRIMARY_RESULTS.name,
        ).requestId!!

        val expectedResultSetId = resultSetIdHasher.hash(listOf("originating_data_fetch_id"))

        with(impressionTester.getImpressionRequests().single()) {
            assertThat(gson.fromJson<QueryProductsRequestData>(this.request)).isEqualTo(
                QueryProductsRequestData(
                    query = "query_placeholder",
                    pageNumber = 0,
                    pageSize = 6,
                    filterKeys = listOf(),
                    doQuerySpellCheck = true,
                    isOneBasedPageNumber = false,
                    returnRetrievalAndRankingDebugInfo = false,
                    enableBrandOffFaireQueryRewrite = true,
                    referrer = SearchRequestReferrer(
                        referrerType = SearchRequestReferrer.SearchRequestReferrerType.NONE,
                    ),
                    rawUserQueryText = "query_placeholder",
                ),
            )

            assertThat(requestId).isEqualTo(expectedRequestId)
            assertThat(retailerToken).isEqualTo(retailerUser.token.id)
            assertThat(userSessionId).isNotNull()
            assertThat(path).isEqualTo("/api/search/query-products/from-inventory/false/query/query_placeholder")
            assertThat(cachedRequestId).isEqualTo("cached_request_id")
            assertThat(resultSetId).isEqualTo(expectedResultSetId)
            // Request was for all 3 containers, even though only 1 of the containers is actually populated with non-zero results
            val expectedContainers = listOf(SEARCH_PRODUCT_RESULTS_PRIMARY_RESULTS, SEARCH_PRODUCT_RESULTS_IRRELEVANCE_CAROUSEL, SEARCH_PRODUCT_RESULTS_SUGGESTED_BRAND_PRODUCTS).joinToString(", ")
            assertThat(productSurfaceContainers).isEqualTo(expectedContainers)
            val expectedContainerVariants = listOf(PRODUCT_CONTAINER_VARIANT_EMPTY, PRODUCT_CONTAINER_VARIANT_EMPTY, PRODUCT_CONTAINER_VARIANT_EMPTY).joinToString(", ")
            assertThat(productContainerVariants).isEqualTo(expectedContainerVariants)
            assertThat(brandSurfaceContainers).isNullOrEmpty()
            assertThat(brandContainerVariants).isNullOrEmpty()
        }

        assertThat(impressionTester.getBrandImpressions()).isEmpty()

        // irrelevant carousel is not shown on page
        with(impressionTester.getProductImpressions().single()) {
            assertThat(productToken).isEqualTo(product.token.id)
            assertThat(containerName).isEqualTo(SEARCH_PRODUCT_RESULTS_PRIMARY_RESULTS.name)
            assertThat(impressionId).isEqualTo(mainGridImpressionId)
            assertThat(cachedRequestId).isEqualTo("cached_request_id")
            assertThat(resultSetId).isEqualTo(expectedResultSetId)
            assertThat(productSurfaceContainer).isEqualTo(SEARCH_PRODUCT_RESULTS_PRIMARY_RESULTS)
            assertThat(productContainerVariant).isEqualTo(PRODUCT_CONTAINER_VARIANT_EMPTY)
        }
    }

    @Test
    fun `search page records originatingDataFetchId and postSlottingCandidateSetId from search response on ProductImpressions`() {
        val retailerUser = retailerUserTesterFactory.create()
        val brand = testSetupHelper.createBrand(initialProductCount = 0)
        val product = testSetupHelper.createProductForBrand(brandToken = brand.token)
        val mainGridImpressionId = impressionsRecorder.generateImpressionId()

        searchServiceClient.overrideProductsForQuery(
            query = "query_placeholder",
            filterKeys = listOf(),
            productTokens = listOf(product.token),
            productImpressionIds = listOf(mainGridImpressionId),
            originatingDataFetchId = "origin-fetch-id",
            postSlottingCandidateSetId = "kq5u8hpqx3tc4fmjdgbn",
        )

        retailerUser.getSearchPageSDUIFilteredComponents(
            query = "query_placeholder",
            filterKeys = listOf(),
            pageNumber = 1L,
            enableBrandOffFaireQueryRewrite = true,
            containerName = SEARCH_PRODUCT_RESULTS_PRIMARY_RESULTS.name,
        )

        with(impressionTester.getProductImpressions().single()) {
            assertThat(productToken).isEqualTo(product.token.id)
            assertThat(originatingDataFetchId).isEqualTo("origin-fetch-id")
            assertThat(postSlottingCandidateSetId).isEqualTo("kq5u8hpqx3tc4fmjdgbn")
        }
    }

    @Test
    fun `search page records impression record -- fields potentially set by NLS are recorded`() {
        val retailerUser = retailerUserTesterFactory.create()
        val brand = testSetupHelper.createBrand(initialProductCount = 0)
        val product = testSetupHelper.createProductForBrand(brandToken = brand.token)
        val mainGridImpressionId = impressionsRecorder.generateImpressionId()

        searchServiceClient.overrideProductsForQuery(
            query = "processed_query_placeholder",
            filterKeys = listOf(),
            productTokens = listOf(product.token),
            productImpressionIds = listOf(mainGridImpressionId),
        )
        searchServiceClient.setProcessQueryTextResponse(
            ProcessQueryTextResponse(
                rawQueryText = "processed_query_placeholder",
                rawUserQueryText = "query_placeholder",
                rawQueryLanguage = Language.ENG.name,
                queryTransformationResults = listOf(),
                processedQueryTexts = ProcessedQueryTexts(
                    trimSpaceQuery = "",
                    englishQuery = "",
                    normalizedQuery = "",
                    normalizedRequestQuery = "",
                    normalizedUnaccentedRequestQuery = "",
                ),
                inferredFilterKeys = listOf(),
                detectedInputType = SearchInputType.SEARCH_INPUT_TYPE_NATURAL_LANGUAGE,
            ),
        )

        val expectedRequestId = retailerUser.getSearchPageSDUIFilteredComponents(
            query = "query_placeholder",
            filterKeys = listOf(),
            pageNumber = 1L,
            enableBrandOffFaireQueryRewrite = true,
            containerName = SEARCH_PRODUCT_RESULTS_PRIMARY_RESULTS.name,
        ).requestId!!

        with(impressionTester.getImpressionRequests().single()) {
            assertThat(gson.fromJson<QueryProductsRequestData>(this.request)).isEqualTo(
                QueryProductsRequestData(
                    query = "processed_query_placeholder",
                    pageNumber = 0,
                    pageSize = 6,
                    filterKeys = listOf(),
                    doQuerySpellCheck = false,
                    isOneBasedPageNumber = false,
                    returnRetrievalAndRankingDebugInfo = false,
                    enableBrandOffFaireQueryRewrite = true,
                    rawUserQueryText = "query_placeholder",
                    inputType = SearchInputType.SEARCH_INPUT_TYPE_NATURAL_LANGUAGE,
                    referrer = SearchRequestReferrer(
                        referrerType = SearchRequestReferrer.SearchRequestReferrerType.NONE,
                    ),
                ),
            )

            assertThat(requestId).isEqualTo(expectedRequestId)
            assertThat(retailerToken).isEqualTo(retailerUser.token.id)
            assertThat(userSessionId).isNotNull()
            assertThat(path).isEqualTo("/api/search/query-products/from-inventory/false/query/processed_query_placeholder")
            val expectedContainers = listOf(SEARCH_PRODUCT_RESULTS_PRIMARY_RESULTS, SEARCH_PRODUCT_RESULTS_IRRELEVANCE_CAROUSEL, SEARCH_PRODUCT_RESULTS_SUGGESTED_BRAND_PRODUCTS).joinToString(", ")
            assertThat(productSurfaceContainers).isEqualTo(expectedContainers)
            val expectedContainerVariants = listOf(PRODUCT_CONTAINER_VARIANT_EMPTY, PRODUCT_CONTAINER_VARIANT_EMPTY, PRODUCT_CONTAINER_VARIANT_EMPTY).joinToString(", ")
            assertThat(productContainerVariants).isEqualTo(expectedContainerVariants)
            assertThat(brandSurfaceContainers).isNullOrEmpty()
            assertThat(brandContainerVariants).isNullOrEmpty()
        }
    }

    @Test
    fun `search page records product search cache impression - mobile app`() {
        val retailerUser = retailerUserTesterFactory.create()
        val brand = testSetupHelper.createBrand(initialProductCount = 0)
        val product = testSetupHelper.createProductForBrand(brandToken = brand.token)
        val mainGridImpressionId = impressionsRecorder.generateImpressionId()

        searchServiceClient.overrideProductsForQuery(
            query = "query_placeholder",
            filterKeys = listOf(),
            productTokens = listOf(product.token),
            productImpressionIds = listOf(mainGridImpressionId),
            cachedRequestId = "cached_request_id",
        )

        val expectedRequestId = actionScopedRequestInformationProvider.asMobileClient {
            retailerUser.getSearchPageSDUIFilteredComponents(
                query = "query_placeholder",
                filterKeys = listOf(),
                pageNumber = 1L,
                enableBrandOffFaireQueryRewrite = true,
                containerName = SEARCH_PRODUCT_RESULTS_PRIMARY_RESULTS.name,
            )
        }.requestId!!

        with(impressionTester.getImpressionRequests().single()) {
            assertThat(gson.fromJson<QueryProductsRequestData>(this.request)).isEqualTo(
                QueryProductsRequestData(
                    query = "query_placeholder",
                    pageNumber = 1,
                    pageSize = 10,
                    filterKeys = listOf(),
                    doQuerySpellCheck = true,
                    isOneBasedPageNumber = true,
                    returnRetrievalAndRankingDebugInfo = false,
                    enableBrandOffFaireQueryRewrite = true,
                    referrer = SearchRequestReferrer(
                        referrerType = SearchRequestReferrer.SearchRequestReferrerType.NONE,
                    ),
                    rawUserQueryText = "query_placeholder",
                ),
            )

            assertThat(requestId).isEqualTo(expectedRequestId)
            assertThat(retailerToken).isEqualTo(retailerUser.token.id)
            assertThat(userSessionId).isNotNull()
            assertThat(path).isEqualTo("/api/search/query-products/from-inventory/false/query/query_placeholder")
            assertThat(cachedRequestId).isEqualTo("cached_request_id")
            val expectedContainers = listOf(SEARCH_PRODUCT_RESULTS_PRIMARY_RESULTS, SEARCH_PRODUCT_RESULTS_IRRELEVANCE_CAROUSEL, SEARCH_PRODUCT_RESULTS_SUGGESTED_BRAND_PRODUCTS).joinToString(", ")
            assertThat(productSurfaceContainers).isEqualTo(expectedContainers)
            val expectedContainerVariants = listOf(PRODUCT_CONTAINER_VARIANT_EMPTY, PRODUCT_CONTAINER_VARIANT_EMPTY, PRODUCT_CONTAINER_VARIANT_EMPTY).joinToString(", ")
            assertThat(productContainerVariants).isEqualTo(expectedContainerVariants)
            assertThat(brandSurfaceContainers).isNullOrEmpty()
            assertThat(brandContainerVariants).isNullOrEmpty()
        }

        assertThat(impressionTester.getBrandImpressions()).isEmpty()

        with(impressionTester.getProductImpressions().single()) {
            assertThat(productToken).isEqualTo(product.token.id)
            assertThat(containerName).isEqualTo(SEARCH_PRODUCT_RESULTS_PRIMARY_RESULTS.name)
            assertThat(impressionId).isEqualTo(mainGridImpressionId)
            assertThat(cachedRequestId).isEqualTo("cached_request_id")
            assertThat(productSurfaceContainer).isEqualTo(SEARCH_PRODUCT_RESULTS_PRIMARY_RESULTS)
            assertThat(productContainerVariant).isEqualTo(PRODUCT_CONTAINER_VARIANT_EMPTY)
        }
    }
}
