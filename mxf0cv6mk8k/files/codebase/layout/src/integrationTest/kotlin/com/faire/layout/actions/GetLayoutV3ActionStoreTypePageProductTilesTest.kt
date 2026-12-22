package com.faire.layout.actions

import com.faire.api.isBadRequest
import com.faire.api.isForbidden
import com.faire.common.Token
import com.faire.common.TokenType.GOOGLE_STORE_TYPE
import com.faire.common.fromJson
import com.faire.core.event.TestEventBus
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.LAYOUT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.events.ImpressionTester
import com.faire.events.ImpressionsRecorder
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.logged_out_store_type_page.GoogleStoreTypeSlugResolver
import com.faire.layout.users.AnonymousUserTester
import com.faire.layout.users.RetailerUserTester
import com.faire.proto.data.GetStoreTypePageProductTilesRequest
import com.faire.proto.data.RequestPaginationData
import com.faire.proto.data.SearchRequestReferrer
import com.faire.retailers.style_quiz.GoogleStoreTypeEvent
import com.faire.search.QueryProductsRequestData
import com.faire.search.TestSearchServiceClient
import com.faire.test.RunJobs
import com.google.gson.Gson
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.LOGGED_OUT_RETAILERS)
internal class GetLayoutV3ActionStoreTypePageProductTilesTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var anonymousUserTesterFactory: AnonymousUserTester.Factory

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var searchServiceClient: TestSearchServiceClient

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var slugResolver: GoogleStoreTypeSlugResolver

    @Inject
    private lateinit var impressionsRecorder: ImpressionsRecorder

    @Inject
    private lateinit var impressionTester: ImpressionTester

    @Inject
    private lateinit var gson: Gson

    @BeforeEach
    fun setUp() {
        slugResolver.invalidate()
    }

    @Test
    fun `throws for logged in retailers`() {
        assertThatThrownBy {
            retailerUserTesterFactory.create().apiLoggedOutFetchStoreTypePageProductTiles(
                GetStoreTypePageProductTilesRequest(
                    googleStoreTypeSlug = "clothing-store",
                    paginationData = RequestPaginationData(pageNumber = 1, pageSize = 5),
                ),
            )
        }.isForbidden()
    }

    @Test
    fun `throws when slug is blank`() {
        assertThatThrownBy {
            anonymousUserTesterFactory.create().apiLoggedOutFetchStoreTypePageProductTiles(
                GetStoreTypePageProductTilesRequest(
                    googleStoreTypeSlug = "   ",
                    paginationData = RequestPaginationData(pageNumber = 1, pageSize = 5),
                ),
            )
        }.isBadRequest("googleStoreTypeSlug must not be blank")
    }

    @Test
    fun `throws when slug exceeds max length`() {
        assertThatThrownBy {
            anonymousUserTesterFactory.create().apiLoggedOutFetchStoreTypePageProductTiles(
                GetStoreTypePageProductTilesRequest(
                    googleStoreTypeSlug = "a".repeat(129),
                    paginationData = RequestPaginationData(pageNumber = 1, pageSize = 5),
                ),
            )
        }.isBadRequest()
    }

    @Test
    fun `throws when pagination fields missing`() {
        val anonymousUserTester = anonymousUserTesterFactory.create()
        assertThatThrownBy {
            anonymousUserTester.apiLoggedOutFetchStoreTypePageProductTiles(
                GetStoreTypePageProductTilesRequest(
                    googleStoreTypeSlug = "clothing-store",
                    paginationData = RequestPaginationData(pageSize = 5),
                ),
            )
        }.isBadRequest("Missing pageNumber")

        assertThatThrownBy {
            anonymousUserTester.apiLoggedOutFetchStoreTypePageProductTiles(
                GetStoreTypePageProductTilesRequest(
                    googleStoreTypeSlug = "clothing-store",
                    paginationData = RequestPaginationData(pageNumber = 1),
                ),
            )
        }.isBadRequest("Missing pageSize")
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `returns empty response when slug does not resolve to a known store type`() {
        publishStoreType("Clothing store")

        val response = anonymousUserTesterFactory.create().apiLoggedOutFetchStoreTypePageProductTiles(
            GetStoreTypePageProductTilesRequest(
                googleStoreTypeSlug = "unknown-store",
                paginationData = RequestPaginationData(pageNumber = 1, pageSize = 5),
            ),
        )

        assertThat(response.productTiles).isEmpty()
        assertThat(response.brandsByToken).isEmpty()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `returns tiles for store types without any category mapping`() {
        val storeType = "Bakery"
        publishStoreType(storeType)
        val brand = testSetupHelper.createBrand(initialProductCount = 0)
        val products = List(2) { testSetupHelper.createProductForBrand(brandToken = brand.token) }
        searchServiceClient.overrideProductsForQuery(
            query = storeType,
            filterKeys = listOf(),
            productTokens = products.map { it.token },
        )

        val response = anonymousUserTesterFactory.create().apiLoggedOutFetchStoreTypePageProductTiles(
            GetStoreTypePageProductTilesRequest(
                googleStoreTypeSlug = "bakery",
                paginationData = RequestPaginationData(pageNumber = 1, pageSize = 5),
            ),
        )

        assertThat(response.productTiles).hasSize(2)
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `happy path returns paginated tiles from product search with the store type as the query`() {
        val storeType = "Clothing store"
        publishStoreType(storeType)
        val brand = testSetupHelper.createBrand(initialProductCount = 0)
        val products = List(5) { testSetupHelper.createProductForBrand(brandToken = brand.token) }
        searchServiceClient.overrideProductsForQuery(
            query = storeType,
            filterKeys = listOf(),
            productTokens = products.map { it.token },
        )

        val response = anonymousUserTesterFactory.create().apiLoggedOutFetchStoreTypePageProductTiles(
            GetStoreTypePageProductTilesRequest(
                googleStoreTypeSlug = "clothing-store",
                paginationData = RequestPaginationData(pageNumber = 1, pageSize = 3),
            ),
        )

        assertThat(response.productTiles).hasSize(3)
        assertThat(response.brandsByToken.keys).containsExactly(brand.token.id)
        assertThat(response.paginationData?.pageNumber).isEqualTo(1)
        assertThat(response.paginationData?.pageSize).isEqualTo(3)
        assertThat(response.requestId).isNotNull()

        with(searchServiceClient.getPreviousSearchProductsRpcSduiRequest()!!) {
            assertThat(processQueryTextResponse!!.rawQueryText).isEqualTo(storeType)
            assertThat(processQueryTextResponse!!.queryTransformationResults).isEmpty()

            assertThat(queryProductsRequest!!.query).isEqualTo(storeType)
            assertThat(queryProductsRequest!!.pageNumber).isEqualTo(1)
            assertThat(queryProductsRequest!!.pageSize).isEqualTo(3)
            assertThat(queryProductsRequest!!.filterKeys).isEmpty()
            assertThat(queryProductsRequest!!.isOneBasedPageNumber).isTrue()
            assertThat(queryProductsRequest!!.doQuerySpellCheck).isFalse()
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `logs product search impression request and product tile impressions`() {
        val storeType = "Gift shop"
        publishStoreType(storeType)
        val brand = testSetupHelper.createBrand(initialProductCount = 0)
        val products = List(2) { testSetupHelper.createProductForBrand(brandToken = brand.token) }
        searchServiceClient.overrideProductsForQuery(
            query = storeType,
            filterKeys = listOf(),
            productTokens = products.map { it.token },
            productImpressionIds = products.map { impressionsRecorder.generateImpressionId() },
        )

        val response = anonymousUserTesterFactory.create().apiLoggedOutFetchStoreTypePageProductTiles(
            GetStoreTypePageProductTilesRequest(
                googleStoreTypeSlug = "gift-shop",
                paginationData = RequestPaginationData(pageNumber = 1, pageSize = 5),
            ),
        )

        with(impressionTester.getImpressionRequests().single()) {
            assertThat(gson.fromJson<QueryProductsRequestData>(this.request)).isEqualTo(
                QueryProductsRequestData(
                    query = storeType,
                    pageNumber = 1,
                    pageSize = 5,
                    filterKeys = listOf(),
                    doQuerySpellCheck = false,
                    isOneBasedPageNumber = true,
                    returnRetrievalAndRankingDebugInfo = false,
                    enableBrandOffFaireQueryRewrite = true,
                    rawUserQueryText = storeType,
                    referrer = SearchRequestReferrer(
                        referrerType = SearchRequestReferrer.SearchRequestReferrerType.NONE,
                    ),
                ),
            )
            assertThat(path).isEqualTo("/api/search/query-products/from-inventory/false/query/$storeType")
            assertThat(requestId).isEqualTo(response.requestId)
        }
        assertThat(impressionTester.getProductImpressions()).hasSize(products.size)
    }

    private fun publishStoreType(googleStoreType: String) {
        eventBus.simulatePublish(
            GoogleStoreTypeEvent(
                version = 1L,
                token = Token.generate<GOOGLE_STORE_TYPE>(),
                googleStoreType = googleStoreType,
                googleStoreTypePluralForm = null,
                active = true,
                activeInContinents = listOf("NA"),
                globalRetailerCount = 100L,
            ),
        )
    }
}
