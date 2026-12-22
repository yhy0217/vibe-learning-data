package com.faire.search_suggestions.producers

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.server_driven_ui_converters.utils.SDUITextFactory
import com.faire.localization.NoopStringTranslator
import com.faire.localization.StringTranslator
import com.faire.proto.data.SearchSuggestionPill
import com.faire.proto.data.SearchSuggestionsComponent
import com.faire.proto.data.TextStyleType
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.inject.ReusableTestModule
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.SEARCH_SUGGESTIONS)
internal class MobileRecentItemsProducerTest {
    @MiskTestModule
    private val module = TestModule()
    private class TestModule : ReusableTestModule() {
        override fun configure() {
            install(
                Modules.override(TestLayoutAppModule()).with(
                    object : KAbstractModule() {
                        override fun configure() {
                            bind<StringTranslator>().to<NoopStringTranslator>()
                        }
                    },
                ),
            )
        }
    }

    @Inject
    private lateinit var producer: MobileRecentItemsProducer

    @Test
    fun `test produces returns null when both components are null`() {
        val result = producer.produces(
            recentQueryTermsComponent = null,
            recentViewedBrandsComponent = null,
        )
        assertThat(result).isNull()
    }

    @Test
    fun `test produces has correct title`() {
        val recentSearchComponent = SearchSuggestionsComponent(
            pills = listOf(
                SearchSuggestionPill(
                    text = SDUITextFactory.createSDUIText("Search", TextStyleType.PARAGRAPH),
                ),
            ),
        )

        val result = producer.produces(
            recentQueryTermsComponent = recentSearchComponent,
            recentViewedBrandsComponent = null,
        )

        assertThat(result).isNotNull()
        assertThat(result!!.title?.slateTextSegments?.firstOrNull()?.content)
            .isEqualTo("search_suggestions.empty_page.recent")
    }

    @Test
    fun `test produces prioritizes recent searches and respects max pill limit`() {
        // Create 4 search pills
        val searchPills = (1..4).map { index ->
            SearchSuggestionPill(
                text = SDUITextFactory.createSDUIText("Search $index", TextStyleType.PARAGRAPH),
            )
        }

        // Create 3 brand pills
        val brandPills = (1..3).map { index ->
            SearchSuggestionPill(
                text = SDUITextFactory.createSDUIText("Brand $index", TextStyleType.PARAGRAPH),
            )
        }

        val recentSearchComponent = SearchSuggestionsComponent(pills = searchPills)
        val recentBrandComponent = SearchSuggestionsComponent(pills = brandPills)

        val result = producer.produces(
            recentQueryTermsComponent = recentSearchComponent,
            recentViewedBrandsComponent = recentBrandComponent,
        )

        assertThat(result).isNotNull()
        assertThat(result!!.pills).hasSize(5)

        // Should have first 3 search pills
        assertThat(result.pills[0].text?.slateTextSegments?.firstOrNull()?.content).isEqualTo("Search 1")
        assertThat(result.pills[1].text?.slateTextSegments?.firstOrNull()?.content).isEqualTo("Search 2")
        assertThat(result.pills[2].text?.slateTextSegments?.firstOrNull()?.content).isEqualTo("Search 3")

        // Should have first 2 brand pills to fill remaining slots
        assertThat(result.pills[3].text?.slateTextSegments?.firstOrNull()?.content).isEqualTo("Brand 1")
        assertThat(result.pills[4].text?.slateTextSegments?.firstOrNull()?.content).isEqualTo("Brand 2")
    }

    @Test
    fun `test produces handles fewer than max pills correctly`() {
        // Create 2 search pills
        val searchPills = (1..2).map { index ->
            SearchSuggestionPill(
                text = SDUITextFactory.createSDUIText("Search $index", TextStyleType.PARAGRAPH),
            )
        }

        // Create 1 brand pill
        val brandPills = listOf(
            SearchSuggestionPill(
                text = SDUITextFactory.createSDUIText("Brand 1", TextStyleType.PARAGRAPH),
            ),
        )

        val recentSearchComponent = SearchSuggestionsComponent(pills = searchPills)
        val recentBrandComponent = SearchSuggestionsComponent(pills = brandPills)

        val result = producer.produces(
            recentQueryTermsComponent = recentSearchComponent,
            recentViewedBrandsComponent = recentBrandComponent,
        )

        assertThat(result).isNotNull()
        assertThat(result!!.pills).hasSize(3)

        // Should have both search pills
        assertThat(result.pills[0].text?.slateTextSegments?.firstOrNull()?.content).isEqualTo("Search 1")
        assertThat(result.pills[1].text?.slateTextSegments?.firstOrNull()?.content).isEqualTo("Search 2")

        // Should have the brand pill
        assertThat(result.pills[2].text?.slateTextSegments?.firstOrNull()?.content).isEqualTo("Brand 1")
    }

    @Test
    fun `test produces has correct variant`() {
        val recentSearchComponent = SearchSuggestionsComponent(
            pills = listOf(
                SearchSuggestionPill(
                    text = SDUITextFactory.createSDUIText("Recent Search", TextStyleType.PARAGRAPH),
                ),
            ),
        )

        val result = producer.produces(
            recentQueryTermsComponent = recentSearchComponent,
            recentViewedBrandsComponent = null,
        )

        assertThat(result).isNotNull()
        assertThat(result!!.variant).isEqualTo(SearchSuggestionsComponent.SearchSuggestionVariant.COLUMN)
    }

    @Test
    fun `test produces has correct responsive pill config`() {
        val recentSearchComponent = SearchSuggestionsComponent(
            pills = listOf(
                SearchSuggestionPill(
                    text = SDUITextFactory.createSDUIText("Recent Search", TextStyleType.PARAGRAPH),
                ),
            ),
        )

        val result = producer.produces(
            recentQueryTermsComponent = recentSearchComponent,
            recentViewedBrandsComponent = null,
        )

        assertThat(result).isNotNull()
        // Should show max 5 items on mobile and tablet only
        assertThat(result!!.responsivePillsConfig?.mobileAndAbove).isEqualTo(5)
        assertThat(result.responsivePillsConfig?.tabletAndAbove).isEqualTo(5)
        // Desktop and XLarge should not be set since this is a mobile/tablet only component
        assertThat(result.responsivePillsConfig?.desktopAndAbove).isNull()
        assertThat(result.responsivePillsConfig?.xLargeAndAbove).isNull()
    }
}
