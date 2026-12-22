package com.faire.layout.actions

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.users.AnonymousUserTester
import com.faire.layout.users.RetailerUserTester
import com.faire.proto.data.FilterSection
import com.faire.proto.data.RefinementContainer
import com.faire.proto.data.RefinementPill
import com.faire.proto.data.RefinementSection
import com.faire.proto.data.SearchProductFilterSectionsRpcResponse
import com.faire.proto.data.WebClientSize
import com.faire.search.TestSearchServiceClient
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.SEARCH)
internal class GetLayoutV3ActionSearchRefinementsTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var anonymousUserTesterFactory: AnonymousUserTester.Factory

    @Inject
    private lateinit var searchServiceClient: TestSearchServiceClient

    private lateinit var retailerUser: RetailerUserTester

    @BeforeEach
    fun beforeEach() {
        retailerUser = retailerUserTesterFactory.create()
    }

    @Test
    fun `search refinements endpoint forwards request parameters to search service`() {
        retailerUser.getSearchPageSDUIRefinements(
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

        retailerUser.getSearchPageSDUIRefinements(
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
        with(searchServiceClient.getProcessQueryTextRequest()!!) {
            assertThat(doQuerySpellCheck).isFalse()
            assertThat(disableQueryRewrite).isTrue()
        }
    }

    @Test
    fun `search refinements endpoint forwards request parameters for logged out users`() {
        val anonymousUser = anonymousUserTesterFactory.create()
        anonymousUser.getSearchPageSDUIRefinements(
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
    }

    @Test
    fun `search refinements endpoint returns refinement sections in menu and pills in bar`() {
        val refinementSections = listOf(
            RefinementSection(
                singleSelect = RefinementSection.SingleSelect(),
                fieldName = FilterSection.FieldName.WHOLESALE_PRICE,
                displayHeader = "Price",
            ),
        )

        val containerPills = listOf(
            RefinementPill(
                toggle = RefinementPill.Toggle(
                    key = "top_shop",
                    displayName = "Top Shop",
                    state = RefinementPill.State.NOT_SELECTED,
                ),
                fieldName = FilterSection.FieldName.TOP_SHOP,
            ),
        )

        searchServiceClient.overrideProductFilterSectionsForQuery(
            query = "test_query",
            filterKeys = listOf(),
            response = SearchProductFilterSectionsRpcResponse(
                refinementContainer = RefinementContainer(
                    refinementSections = refinementSections,
                    refinementPills = containerPills,
                ),
                formattedTotalProductsCount = "150",
                totalProductsCount = 150,
            ),
        )

        val response = retailerUser.getSearchPageSDUIRefinements(
            query = "test_query",
            filterKeys = listOf(),
        )

        // Pills appear in the bar
        assertThat(response.bar!!.refinementPills).isEqualTo(containerPills)

        // First menu section is the RefinementPillList containing the same pills
        val firstSection = response.menu!!.sections.first()
        assertThat(firstSection.fieldName).isEqualTo(FilterSection.FieldName.QUICK_TOGGLES)
        assertThat(firstSection.refinementPillList).isNotNull()
        assertThat(firstSection.refinementPillList!!.refinementPills).isEqualTo(containerPills)

        // Pill list section has correct viewports
        assertThat(firstSection.viewports).containsExactly(WebClientSize.MOBILE, WebClientSize.TABLET)

        // Remaining menu sections are the original refinement sections
        assertThat(response.menu!!.sections.drop(1)).isEqualTo(refinementSections)

        assertThat(response.formattedTotalProductsCount).isEqualTo("150")
        assertThat(response.totalProductsCount).isEqualTo(150)
    }

    @Test
    fun `search refinements endpoint returns empty response when no data`() {
        val response = retailerUser.getSearchPageSDUIRefinements(
            query = "test_query",
            filterKeys = listOf(),
        )

        assertThat(response.menu!!.sections).isEmpty()
        assertThat(response.bar!!.refinementPills).isEmpty()
        assertThat(response.formattedTotalProductsCount).isNull()
    }

    @Test
    fun `search refinements endpoint returns selectedKeyCount of zero when not set`() {
        val response = retailerUser.getSearchPageSDUIRefinements(
            query = "test_query",
            filterKeys = listOf(),
        )
        assertThat(response.selectedKeyCount).isEqualTo(0)
    }

    @Test
    fun `search refinements endpoint computes selectedKeyCount from post-processed container`() {
        val pills = listOf(
            togglePill("pill_1", RefinementPill.State.SELECTED),
            togglePill("pill_2", RefinementPill.State.SELECTED),
            togglePill("pill_3", RefinementPill.State.NOT_SELECTED),
        )

        searchServiceClient.overrideProductFilterSectionsForQuery(
            query = "test_query",
            filterKeys = listOf("pill_1", "pill_2"),
            response = SearchProductFilterSectionsRpcResponse(
                refinementContainer = RefinementContainer(refinementPills = pills),
            ),
        )

        val response = retailerUser.getSearchPageSDUIRefinements(
            query = "test_query",
            filterKeys = listOf("pill_1", "pill_2"),
        )
        assertThat(response.selectedKeyCount).isEqualTo(2)
    }

    @Test
    fun `search refinements endpoint does not add pill list section when no pills`() {
        val refinementSections = listOf(
            RefinementSection(
                singleSelect = RefinementSection.SingleSelect(),
                fieldName = FilterSection.FieldName.WHOLESALE_PRICE,
                displayHeader = "Price",
            ),
        )

        searchServiceClient.overrideProductFilterSectionsForQuery(
            query = "test_query",
            filterKeys = listOf(),
            response = SearchProductFilterSectionsRpcResponse(
                refinementContainer = RefinementContainer(
                    refinementSections = refinementSections,
                    refinementPills = listOf(),
                ),
            ),
        )

        val response = retailerUser.getSearchPageSDUIRefinements(
            query = "test_query",
            filterKeys = listOf(),
        )

        // No pill list section should be prepended when pills are empty
        assertThat(response.menu!!.sections).isEqualTo(refinementSections)
        assertThat(response.bar!!.refinementPills).isEmpty()
    }

    @Test
    fun `search refinements pill list section has viewports set to MOBILE and TABLET`() {
        val containerPills = listOf(
            RefinementPill(
                toggle = RefinementPill.Toggle(
                    key = "pill_1",
                    displayName = "Pill 1",
                    state = RefinementPill.State.NOT_SELECTED,
                ),
            ),
        )

        searchServiceClient.overrideProductFilterSectionsForQuery(
            query = "test_query",
            filterKeys = listOf(),
            response = SearchProductFilterSectionsRpcResponse(
                refinementContainer = RefinementContainer(
                    refinementPills = containerPills,
                ),
            ),
        )

        val response = retailerUser.getSearchPageSDUIRefinements(
            query = "test_query",
            filterKeys = listOf(),
        )

        val pillListSection = response.menu!!.sections.first()
        assertThat(pillListSection.fieldName).isEqualTo(FilterSection.FieldName.QUICK_TOGGLES)
        assertThat(pillListSection.displayHeader).isNull()
        assertThat(pillListSection.onViewActions).isEmpty()
        assertThat(pillListSection.viewports).containsExactly(WebClientSize.MOBILE, WebClientSize.TABLET)
    }

    private fun togglePill(key: String, state: RefinementPill.State): RefinementPill = RefinementPill(
        toggle = RefinementPill.Toggle(key = key, displayName = key, state = state),
    )
}
