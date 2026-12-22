package com.faire.search_suggestions.producers

import com.faire.common.UrlFactory
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.StringTranslator
import com.faire.proto.data.SearchRequestReferrer.SearchRequestReferrerType
import com.faire.proto.data.SearchSuggestionPill.PillVariant
import com.faire.proto.data.SearchSuggestionResponse
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SEARCH_SUGGESTIONS)
internal class TrendingSearchTermsProducerTest {

    private val urlFactoryBuilderProvider = mockk<UrlFactory.Builder.Provider>()
    private val stringTranslator = mockk<StringTranslator>()

    private lateinit var producer: TrendingSearchTermsProducer

    @BeforeEach
    fun setUp() {
        val urlFactory = mockk<UrlFactory>(relaxed = true)
        val urlFactoryBuilder = mockk<UrlFactory.Builder>()
        every { urlFactoryBuilderProvider.get() } returns urlFactoryBuilder
        every { urlFactoryBuilder.build(viewOnTheWeb = true) } returns urlFactory
        every { stringTranslator.get("layout.trending_searches.main") } returns "Trending Searches"

        producer = TrendingSearchTermsProducer(urlFactoryBuilderProvider, stringTranslator)
    }

    @Test
    fun `trending pills use TRENDING_SEARCH variant`() {
        val recommendations = listOf(
            SearchSuggestionResponse.SearchRecommendation(name = "candles"),
            SearchSuggestionResponse.SearchRecommendation(name = "vases"),
        )

        val result = producer.produces(recommendations)

        assertThat(result).isNotNull()
        val pills = result!!.mobileAndTabletComponent.pills
        assertThat(pills).hasSize(2)
        assertThat(pills).allSatisfy { pill ->
            assertThat(pill.variant).isEqualTo(PillVariant.TRENDING_SEARCH)
        }
    }

    @Test
    fun `trending pills have trending_searches eventPillType for analytics`() {
        val recommendations = listOf(
            SearchSuggestionResponse.SearchRecommendation(name = "candles"),
            SearchSuggestionResponse.SearchRecommendation(name = "vases"),
        )

        val result = producer.produces(recommendations)

        assertThat(result).isNotNull()
        val pills = result!!.mobileAndTabletComponent.pills
        assertThat(pills).hasSize(2)
        assertThat(pills).allSatisfy { pill ->
            assertThat(pill.eventPillType)
                .describedAs("Analytics pill type should be trending_searches")
                .isEqualTo("trending_searches")
        }
    }

    @Test
    fun `desktop and tablet components also have correct analytics pill type`() {
        val recommendations = listOf(
            SearchSuggestionResponse.SearchRecommendation(name = "candles"),
        )

        val result = producer.produces(recommendations)

        assertThat(result).isNotNull()
        val desktopPills = result!!.desktopAndAboveComponent.pills
        assertThat(desktopPills).hasSize(1)
        assertThat(desktopPills.first().eventPillType).isEqualTo("trending_searches")
        assertThat(desktopPills.first().variant).isEqualTo(PillVariant.TRENDING_SEARCH)
    }

    @Test
    fun `trending pills have surfaceToken with referrer type`() {
        val recommendations = listOf(
            SearchSuggestionResponse.SearchRecommendation(name = "candles"),
            SearchSuggestionResponse.SearchRecommendation(name = "vases"),
        )

        val result = producer.produces(recommendations)

        val pills = result!!.mobileAndTabletComponent.pills
        assertThat(pills.map { it.surfaceToken }).containsExactly(
            SearchRequestReferrerType.SUGGESTIONS_TRENDING_SEARCHES,
            SearchRequestReferrerType.SUGGESTIONS_TRENDING_SEARCHES,
        )
    }

    @Test
    fun `returns null when recommendations list is empty`() {
        val result = producer.produces(listOf())

        assertThat(result).isNull()
    }
}
