package com.faire.layout.actions

import com.faire.api.isBadRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.users.AnonymousUserTester
import com.faire.layout.users.RetailerUserTester
import com.faire.proto.data.FilterOption
import com.faire.proto.data.FilterSection
import com.faire.proto.data.RefinementContainer
import com.faire.proto.data.RefinementPill
import com.faire.proto.data.SearchFilterPill
import com.faire.proto.data.SearchProductFilterSectionsRpcResponse
import com.faire.proto.data.SearchProductQuerySuggestion
import com.faire.search.TestSearchServiceClient
import com.faire.search.options.MakerValueOption
import com.squareup.wire.GrpcException
import com.squareup.wire.GrpcStatus
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.SEARCH)
internal class GetLayoutV3ActionSearchFiltersTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var searchServiceClient: TestSearchServiceClient

    @Inject
    private lateinit var anonymousUserTesterFactory: AnonymousUserTester.Factory

    private lateinit var retailerUser: RetailerUserTester

    @BeforeEach
    fun beforeEach() {
        retailerUser = retailerUserTesterFactory.create()
    }

    @Test
    fun `search page filters endpoint forward all request parameters to search service`() {
        retailerUser.getSearchPageSDUIFilters(
            query = "query_1",
            filterKeys = listOf(),
            doQuerySpellCheck = true,
        )

        with(searchServiceClient.getPreviousSearchProductFilterRequest()!!) {
            assertThat(processQueryTextResponse!!.rawQueryText).isEqualTo("query_1")
            assertThat(queryProductsRequest!!.query).isEqualTo("query_1")
            assertThat(queryProductsRequest!!.filterKeys).isEmpty()
            assertThat(queryProductsRequest!!.doQuerySpellCheck).isTrue()
            assertThat(queryProductsRequest!!.enableBrandOffFaireQueryRewrite).isFalse()
            assertThat(retailerToken).isEqualTo(retailerUser.token.id)
            assertThat(requestId).isNotNull()
        }

        retailerUser.getSearchPageSDUIFilters(
            query = "query_2",
            filterKeys = listOf("filter_key_1", "filter_key_2"),
            doQuerySpellCheck = false,
            enableBrandOffFaireQueryRewrite = true,
        )

        with(searchServiceClient.getPreviousSearchProductFilterRequest()!!) {
            assertThat(processQueryTextResponse!!.rawQueryText).isEqualTo("query_2")
            assertThat(queryProductsRequest!!.query).isEqualTo("query_2")
            assertThat(queryProductsRequest!!.filterKeys).containsExactly("filter_key_1", "filter_key_2")
            assertThat(queryProductsRequest!!.doQuerySpellCheck).isFalse()
            assertThat(queryProductsRequest!!.enableBrandOffFaireQueryRewrite).isTrue()
            assertThat(retailerToken).isEqualTo(retailerUser.token.id)
            assertThat(requestId).isNotNull()
        }
    }

    @Test
    fun `search page filters escape disables spell check and query rewrite`() {
        retailerUser.getSearchPageSDUIFilters(
            query = "query_1",
            filterKeys = listOf(),
            doQuerySpellCheck = false,
        )

        with(searchServiceClient.getProcessQueryTextRequest()!!) {
            assertThat(query).isEqualTo("query_1")
            assertThat(doQuerySpellCheck).isFalse()
            assertThat(disableQueryRewrite).isTrue()
        }
    }

    @Test
    fun `search page filters endpoint forward all request parameters to search service for logged out users`() {
        val anonymousUserTester = anonymousUserTesterFactory.create()
        anonymousUserTester.getSearchPageSDUIFilters(
            query = "query_1",
            filterKeys = listOf(),
            doQuerySpellCheck = true,
        )

        with(searchServiceClient.getPreviousSearchProductFilterRequest()!!) {
            assertThat(processQueryTextResponse!!.rawQueryText).isEqualTo("query_1")
            assertThat(queryProductsRequest!!.query).isEqualTo("query_1")
            assertThat(queryProductsRequest!!.filterKeys).isEmpty()
            assertThat(queryProductsRequest!!.doQuerySpellCheck).isTrue()
            assertThat(retailerToken).isNull()
            assertThat(requestId).isNotNull()
        }

        anonymousUserTester.getSearchPageSDUIFilters(
            query = "query_2",
            filterKeys = listOf("filter_key_1", "filter_key_2"),
            doQuerySpellCheck = false,
        )

        with(searchServiceClient.getPreviousSearchProductFilterRequest()!!) {
            assertThat(processQueryTextResponse!!.rawQueryText).isEqualTo("query_2")
            assertThat(queryProductsRequest!!.query).isEqualTo("query_2")
            assertThat(queryProductsRequest!!.filterKeys).containsExactly("filter_key_1", "filter_key_2")
            assertThat(queryProductsRequest!!.doQuerySpellCheck).isFalse()
            assertThat(retailerToken).isNull()
            assertThat(requestId).isNotNull()
        }
    }

    @Test
    fun `search page filters endpoint returns an empty response`() {
        val emptyResponse = retailerUser.getSearchPageSDUIFilters(
            query = "test_query",
            filterKeys = listOf(),
        )
        assertThat(emptyResponse.filterSections).isEmpty()
        assertThat(emptyResponse.formattedTotalProductsCount).isNull()

        val filterSections = listOf(
            FilterSection(
                options = listOf(
                    FilterOption(
                        key = "${MakerValueOption.OPTION_KEY_PREFIX}hand_made",
                        displayName = "Handmade",
                        resultsCount = 1,
                    ),
                ),
                fieldName = FilterSection.FieldName.MAKER_VALUE,
                displayName = "Maker Value",
            ),
        )
        searchServiceClient.overrideProductFilterSectionsForQuery(
            query = "test_query",
            filterKeys = listOf(),
            response = SearchProductFilterSectionsRpcResponse(
                formattedTotalProductsCount = "200",
                refinementContainer = RefinementContainer(
                    refinementPills = listOf(),
                    filterSections = filterSections,
                ),
            ),
        )

        val response = retailerUser.getSearchPageSDUIFilters(
            query = "test_query",
            filterKeys = listOf(),
        )
        assertThat(response.filterSections).hasSize(1)
        assertThat(response.formattedTotalProductsCount).isEqualTo("200")
    }

    @Test
    fun `search page filters endpoint returns an empty response for logged out users`() {
        val anonymousUserTester = anonymousUserTesterFactory.create()
        val emptyResponse = anonymousUserTester.getSearchPageSDUIFilters(
            query = "test_query",
            filterKeys = listOf(),
        )
        assertThat(emptyResponse.filterSections).isEmpty()

        val filterSections = listOf(
            FilterSection(
                options = listOf(
                    FilterOption(
                        key = "${MakerValueOption.OPTION_KEY_PREFIX}hand_made",
                        displayName = "Handmade",
                        resultsCount = 1,
                    ),
                ),
                fieldName = FilterSection.FieldName.MAKER_VALUE,
                displayName = "Maker Value",
            ),
        )
        searchServiceClient.overrideProductFilterSectionsForQuery(
            query = "test_query",
            filterKeys = listOf(),
            response = SearchProductFilterSectionsRpcResponse(
                searchFilterPills = listOf(
                    SearchFilterPill(
                        SearchProductQuerySuggestion(
                            displayName = "test",
                            queryTerm = "query",
                            isInvisible = false,
                        ),
                    ),
                ),
                refinementContainer = RefinementContainer(
                    refinementPills = listOf(),
                    filterSections = filterSections,
                ),
            ),
        )

        val response = anonymousUserTester.getSearchPageSDUIFilters(
            query = "test_query",
            filterKeys = listOf(),
        )
        assertThat(response.filterSections).hasSize(1)
        assertThat(response.searchFilterPills).hasSize(1)
    }

    @Test
    fun `product search filters omits refinement pills and keeps all filter sections`() {
        val topShopPill = RefinementPill(
            toggle = RefinementPill.Toggle(key = "top_shop", displayName = "Top Shop"),
            fieldName = FilterSection.FieldName.TOP_SHOP,
        )
        val topShopFilterSection = FilterSection(
            fieldName = FilterSection.FieldName.TOP_SHOP,
            selectionType = FilterSection.SelectionType.TOGGLE,
        )
        val makerValueFilterSection = FilterSection(fieldName = FilterSection.FieldName.MAKER_VALUE)

        searchServiceClient.overrideProductFilterSectionsForQuery(
            query = "test_query",
            filterKeys = listOf(),
            response = SearchProductFilterSectionsRpcResponse(
                refinementContainer = RefinementContainer(
                    refinementPills = listOf(topShopPill),
                    filterSections = listOf(topShopFilterSection, makerValueFilterSection),
                ),
            ),
        )

        val response = retailerUser.getSearchPageSDUIFilters(query = "test_query")

        assertThat(response.refinementPills).isEmpty()
        assertThat(response.filterSections).containsExactly(topShopFilterSection, makerValueFilterSection)
    }

    @Test
    fun `search page filters endpoint returns 400 for a blank query without calling search service`() {
        assertThatThrownBy {
            retailerUser.getSearchPageSDUIFilters(query = "  ")
        }.isBadRequest("Search query must not be blank")

        assertThat(searchServiceClient.getProcessQueryTextRequest()).isNull()
        assertThat(searchServiceClient.getPreviousSearchProductFilterRequest()).isNull()
    }

    @Test
    fun `search page filters endpoint returns 400 for a blank query for logged out users`() {
        val anonymousUserTester = anonymousUserTesterFactory.create()

        assertThatThrownBy {
            anonymousUserTester.getSearchPageSDUIFilters(query = " ", filterKeys = listOf())
        }.isBadRequest("Search query must not be blank")

        assertThat(searchServiceClient.getPreviousSearchProductFilterRequest()).isNull()
    }

    @Test
    fun `search page filters endpoint returns 400 when search service rejects the query as invalid`() {
        searchServiceClient.setNextException(
            GrpcException(GrpcStatus.INVALID_ARGUMENT, "Search query must not be null or blank"),
        )

        assertThatThrownBy {
            retailerUser.getSearchPageSDUIFilters(query = "test_query")
        }.isBadRequest("Search query must not be null or blank")
    }
}
