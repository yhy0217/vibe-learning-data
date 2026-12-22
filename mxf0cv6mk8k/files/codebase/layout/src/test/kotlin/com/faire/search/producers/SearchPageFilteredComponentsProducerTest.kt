package com.faire.search.producers

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.layout.LayoutServiceSetting.SEARCH_GRID_END_REFINEMENT_CARDS_260820
import com.faire.layout.page_template.PageTemplateSelector
import com.faire.proto.data.Image
import com.faire.proto.data.ProcessQueryTextResponse
import com.faire.proto.data.QueryProductsRequest
import com.faire.proto.data.RefinementKind.NARROWING
import com.faire.proto.data.SearchProductsRpcSduiResponse
import com.faire.search.producers.RefinementCardPlacement.GRID_END
import com.faire.search.producers.SearchRefinementCardsProducer.RefinementCard
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class SearchPageFilteredComponentsProducerTest {

    private val settings = mockk<Settings>(relaxed = true)

    private val producer = SearchPageFilteredComponentsProducer(settings = settings)

    private val retailerSessionData = mockk<RetailerSessionData>(relaxed = true)
    private val searchProductsResponse = mockk<SearchProductsRpcSduiResponse>(relaxed = true)
    private val pageTemplate = mockk<PageTemplateSelector.PageTemplateData>(relaxed = true)
    private val queryProductsRequest = mockk<QueryProductsRequest>(relaxed = true)
    private val processQueryTextResponse = mockk<ProcessQueryTextResponse>(relaxed = true)
    private fun makeRefinementCard(text: String): RefinementCard = RefinementCard(
        displayText = text,
        refinementQuery = text.lowercase(),
        image = Image(),
        kind = NARROWING,
    )

    private val gridEndCards = listOf(makeRefinementCard("D"), makeRefinementCard("E"), makeRefinementCard("F"))

    private fun callProducer(
        refinementCards: RefinementCardsByPlacement,
    ): SearchPageFilteredComponentsProducer.SearchPageFilteredComponents = producer.produces(
        requestId = "test-request-id",
        sessionData = retailerSessionData,
        pageTemplate = pageTemplate,
        searchProductsRpcSduiResponse = searchProductsResponse,
        searchBrandsRpcResponse = null,
        queryProductsRequest = queryProductsRequest,
        processQueryTextResponse = processQueryTextResponse,
        refinementCards = refinementCards,
        missionSearchResults = listOf(),
    )

    @ParameterizedTest(name = "gridEnd={0}")
    @ValueSource(booleans = [false, true])
    fun `serves grid-end cards when the setting is on and is eligible in both arms`(gridEndOn: Boolean) {
        every { settings.get(any<RetailerSessionData>(), SEARCH_GRID_END_REFINEMENT_CARDS_260820) } returns gridEndOn

        val result = callProducer(refinementCards = RefinementCardsByPlacement(mapOf(GRID_END to gridEndCards)))

        assertThat(result.refinementCards[GRID_END]).isEqualTo(if (gridEndOn) gridEndCards else listOf())
        assertThat(result.eligibleForGridEndRefinement).isTrue()
    }

    @ParameterizedTest(name = "settingOn={0}")
    @ValueSource(booleans = [false, true])
    fun `serves no cards and reports ineligible when upstream cards are empty`(settingOn: Boolean) {
        every { settings.get(any<RetailerSessionData>(), SEARCH_GRID_END_REFINEMENT_CARDS_260820) } returns settingOn

        val result = callProducer(refinementCards = RefinementCardsByPlacement(mapOf()))

        assertThat(result.refinementCards[GRID_END]).isEmpty()
        assertThat(result.eligibleForGridEndRefinement).isFalse()
    }
}
