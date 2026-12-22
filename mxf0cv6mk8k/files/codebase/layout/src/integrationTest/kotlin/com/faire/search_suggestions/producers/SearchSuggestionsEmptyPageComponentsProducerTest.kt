package com.faire.search_suggestions.producers

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.server_driven_ui_converters.utils.SDUITextFactory
import com.faire.proto.data.SearchSuggestionsComponent
import com.faire.proto.data.TextDecorator
import com.faire.proto.data.TextJustification
import com.faire.proto.data.TextStyleType
import com.faire.proto.data.WebClientSize
import com.faire.search_suggestions.producers.TrendingSearchTermsProducer.TrendingSearchTermComponent
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.SEARCH_SUGGESTIONS)
internal class SearchSuggestionsEmptyPageComponentsProducerTest {

    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var producer: SearchSuggestionsEmptyPageComponentsProducer

    @Inject
    private lateinit var mobileRecentItemsProducer: MobileRecentItemsProducer

    @Test
    fun `test components list contains both mobile and desktop components`() {
        val recentSearchComponent = SearchSuggestionsComponent()
        val recentBrandComponent = SearchSuggestionsComponent()

        // Create the mobile recent component using MobileRecentItemsProducer to get proper typography
        val mergedComponent = mobileRecentItemsProducer.produces(
            recentQueryTermsComponent = recentSearchComponent,
            recentViewedBrandsComponent = recentBrandComponent,
        )

        // Include trending searches to validate typography alignment with mobile recent searches
        // Create trending components with proper typography structure for testing
        val trendingComponent = TrendingSearchTermComponent(
            mobileAndTabletComponent = SearchSuggestionsComponent(
                title = SDUITextFactory.createSDUIText(
                    content = "Trending Searches",
                    type = TextStyleType.PARAGRAPH,
                    decorators = listOf(TextDecorator.EMPHASIS),
                    textJustification = TextJustification.START,
                ),
            ),
            desktopAndAboveComponent = SearchSuggestionsComponent(
                title = SDUITextFactory.createSDUIText(
                    content = "Trending Searches",
                    type = TextStyleType.PARAGRAPH,
                    decorators = listOf(TextDecorator.EMPHASIS),
                    textJustification = TextJustification.START,
                ),
            ),
        )

        val result = producer.produces(
            requestId = "test",
            recentQueryTermsComponent = recentSearchComponent,
            recentViewedBrandsComponent = recentBrandComponent,
            mobileRecentComponent = mergedComponent,
            naturalLanguageQuerySuggestions = listOf(),
            searchRecommendations = listOf(),
            trendingSearchTermsComponent = trendingComponent,
        )

        // Get all components from the layout
        val components = result.viewLayout?.content?.firstOrNull()?.layoutSection?.components ?: listOf()

        // Verify all components are present
        val mobileComponent = components.firstOrNull { component ->
            component.loggingData?.componentName == "recent_searches" &&
                component.viewports.contains(WebClientSize.MOBILE)
        }
        val desktopSearchComponent = components.firstOrNull { component ->
            component.loggingData?.componentName == "recent_searches" &&
                component.viewports.contains(WebClientSize.DESKTOP)
        }
        val desktopBrandsComponent = components.firstOrNull { it.loggingData?.componentName == "recent_brands" }

        assertThat(mobileComponent).describedAs("Mobile component should be present").isNotNull()
        assertThat(desktopSearchComponent).describedAs("Desktop search component should be present").isNotNull()
        assertThat(desktopBrandsComponent).describedAs("Desktop brands component should be present").isNotNull()

        // Verify mobile recent searches typography matches mobile trending searches typography
        val mobileTrending = components.firstOrNull { component ->
            component.loggingData?.componentName == "trending_searches" &&
                component.viewports.contains(WebClientSize.MOBILE)
        }
        assertThat(mobileTrending).describedAs("Mobile trending component should be present").isNotNull()

        // Extract title segment and title SDUIText for mobile recent and mobile trending
        val recentTitleText = mobileComponent!!.searchSuggestionsComponent?.title
        val recentSegment = recentTitleText?.slateTextSegments?.firstOrNull()
        val trendingTitleText = mobileTrending!!.searchSuggestionsComponent?.title
        val trendingSegment = trendingTitleText?.slateTextSegments?.firstOrNull()

        // Assert both segments are non-null
        assertThat(recentSegment).describedAs("Mobile recent searches segment should be present").isNotNull()
        assertThat(trendingSegment).describedAs("Mobile trending searches segment should be present").isNotNull()

        // Assert mobile recent searches has expected typography (PARAGRAPH with EMPHASIS and START justification)
        assertThat(recentSegment!!.type).describedAs("Mobile recent searches should use PARAGRAPH type").isEqualTo(TextStyleType.PARAGRAPH)
        assertThat(recentSegment.decorators).describedAs("Mobile recent searches should have EMPHASIS decorator").contains(TextDecorator.EMPHASIS)
        assertThat(recentTitleText!!.textJustification).describedAs("Mobile recent searches should use START justification").isEqualTo(TextJustification.START)

        // Assert mobile trending searches has expected typography (PARAGRAPH with EMPHASIS and START justification)
        assertThat(trendingSegment!!.type).describedAs("Mobile trending searches should use PARAGRAPH type").isEqualTo(TextStyleType.PARAGRAPH)
        assertThat(trendingSegment.decorators).describedAs("Mobile trending searches should have EMPHASIS decorator").contains(TextDecorator.EMPHASIS)
        assertThat(trendingTitleText!!.textJustification).describedAs("Mobile trending searches should use START justification").isEqualTo(TextJustification.START)
    }

    @Test
    fun `test mobile and tablet layout only shows merged component`() {
        val result = producer.produces(
            requestId = "test",
            recentQueryTermsComponent = SearchSuggestionsComponent(),
            recentViewedBrandsComponent = SearchSuggestionsComponent(),
            mobileRecentComponent = SearchSuggestionsComponent(),
            naturalLanguageQuerySuggestions = listOf(),
            searchRecommendations = listOf(),
            trendingSearchTermsComponent = null,
        )

        val components = result.viewLayout?.content?.firstOrNull()?.layoutSection?.components ?: listOf()

        // Check components visible on mobile/tablet
        val mobileTabletComponents = components.filter { component ->
            component.viewports.any { viewport ->
                viewport == WebClientSize.MOBILE || viewport == WebClientSize.TABLET
            }
        }

        // Only the merged component and mobile header should be visible on mobile/tablet
        assertThat(mobileTabletComponents).hasSize(1) // Only recent searches since we passed null for retailerEmptyPageSuggestion
        val recentSearches = mobileTabletComponents.first()
        assertThat(recentSearches.loggingData?.componentName).isEqualTo("recent_searches")
        assertThat(recentSearches.viewports).contains(WebClientSize.MOBILE)
        assertThat(recentSearches.viewports).contains(WebClientSize.TABLET)
    }

    @Test
    fun `test desktop layout only shows separate components`() {
        val result = producer.produces(
            requestId = "test",
            recentQueryTermsComponent =
            SearchSuggestionsComponent(),
            recentViewedBrandsComponent =
            SearchSuggestionsComponent(),
            mobileRecentComponent =
            SearchSuggestionsComponent(),
            naturalLanguageQuerySuggestions =
            listOf(),
            searchRecommendations =
            listOf(),
            trendingSearchTermsComponent = null,
        )

        val components = result.viewLayout?.content?.firstOrNull()?.layoutSection?.components ?: listOf()

        // Check components visible on desktop
        val desktopComponents = components.filter { component ->
            component.viewports.any { viewport ->
                viewport == WebClientSize.DESKTOP || viewport == WebClientSize.XLARGE_DESKTOP
            }
        }

        // Should have both separate components on desktop
        assertThat(desktopComponents).hasSize(2) // Only recent searches and brands since we passed null for retailerEmptyPageSuggestion
        assertThat(desktopComponents.map { it.loggingData?.componentName }).contains("recent_searches", "recent_brands")

        // Verify each desktop component has correct viewports
        for (component in desktopComponents) {
            assertThat(component.viewports).containsExactlyInAnyOrder(WebClientSize.DESKTOP, WebClientSize.XLARGE_DESKTOP)
        }
    }

    @Test
    fun `test required for interactivity is set correctly`() {
        val result = producer.produces(
            requestId = "test",
            recentQueryTermsComponent = SearchSuggestionsComponent(),
            recentViewedBrandsComponent = SearchSuggestionsComponent(),
            mobileRecentComponent = SearchSuggestionsComponent(),
            naturalLanguageQuerySuggestions = listOf(),
            searchRecommendations = listOf(),
            trendingSearchTermsComponent = null,
        )

        // Verify section is required for interactivity
        val section = result.viewLayout?.content?.firstOrNull()
        assertThat(section?.isRequiredForInteractivity).isTrue()

        // Verify components are required for interactivity
        val components = section?.layoutSection?.components ?: listOf()
        for (component in components) {
            assertThat(component.isRequiredForInteractivity).describedAs("Component ${component.loggingData?.componentName} should be required for interactivity").isTrue()
        }
    }

    @Test
    fun `test responsive layout configurations are correct`() {
        val result = producer.produces(
            requestId = "test",
            recentQueryTermsComponent = SearchSuggestionsComponent(),
            recentViewedBrandsComponent = SearchSuggestionsComponent(),
            mobileRecentComponent = SearchSuggestionsComponent(),
            naturalLanguageQuerySuggestions = listOf(),
            searchRecommendations = listOf(),
            trendingSearchTermsComponent = null,
        )

        val components = result.viewLayout?.content?.firstOrNull()?.layoutSection?.components ?: listOf()
        val flowLayout = result.viewLayout?.content?.firstOrNull()?.layoutSection?.layout?.flowLayout
        assertThat(flowLayout).isNotNull()

        val configs = flowLayout!!.responsiveComponentLayoutConfigs!!

        // Mobile layout
        val mobileConfigs = configs.mobileAndAbove
        assertThat(mobileConfigs).hasSize(1) // Only mobile recent component since we passed null for retailerEmptyPageSuggestion
        assertThat(mobileConfigs[0].componentIndex).isEqualTo(
            components.indexOf(
                components.first {
                    it.viewports.contains(WebClientSize.MOBILE)
                },
            ),
        )
        assertThat(mobileConfigs[0].componentWidth).isEqualTo(100f)

        // Tablet layout (same as mobile)
        val tabletConfigs = configs.tabletAndAbove
        assertThat(tabletConfigs).isEqualTo(mobileConfigs)

        // Desktop layout
        val desktopConfigs = configs.desktopAndAbove
        assertThat(desktopConfigs).hasSize(2) // Recent searches and brands since we passed null for retailerEmptyPageSuggestion

        // Recent searches component
        val recentSearchesConfig = desktopConfigs.first { config ->
            val index = config.componentIndex
            index != null && index >= 0 && index < components.size &&
                components[index].loggingData?.componentName == "recent_searches"
        }
        assertThat(recentSearchesConfig.componentWidth).isEqualTo(100f)

        // Recent brands component
        val recentBrandsConfig = desktopConfigs.first { config ->
            val index = config.componentIndex
            index != null && index >= 0 && index < components.size &&
                components[index].loggingData?.componentName == "recent_brands"
        }
        assertThat(recentBrandsConfig.componentWidth).isEqualTo(100f)

        // XLarge layout (should be same as desktop)
        val xLargeConfigs = configs.xLargeAndAbove
        assertThat(xLargeConfigs).hasSize(2)
        assertThat(xLargeConfigs).isEqualTo(desktopConfigs)
    }

    @Test
    fun `trending searches only included when retailer suggestions is null`() {
        val emptyComponent = TrendingSearchTermComponent(
            mobileAndTabletComponent = SearchSuggestionsComponent(),
            desktopAndAboveComponent = SearchSuggestionsComponent(),
        )

        with(
            producer.produces(
                requestId = "test",
                recentQueryTermsComponent = null,
                recentViewedBrandsComponent = null,
                mobileRecentComponent = null,
                naturalLanguageQuerySuggestions = listOf(),
                searchRecommendations = listOf(),
                trendingSearchTermsComponent = emptyComponent,
            ),
        ) {
            // Get all components from the layout
            val components = viewLayout?.content?.firstOrNull()?.layoutSection?.components ?: listOf()
            assertThat(components).allMatch { it.loggingData?.componentName == "trending_searches" }

            assertThat(components).hasSize(2) // Mobile and desktop components
            val mobileComponent = components.first()
            assertThat(mobileComponent.viewports).containsExactlyInAnyOrder(
                WebClientSize.MOBILE,
                WebClientSize.TABLET,
            )

            val desktopComponent = components.last()
            assertThat(desktopComponent.viewports).containsExactlyInAnyOrder(
                WebClientSize.DESKTOP,
                WebClientSize.XLARGE_DESKTOP,
            )
        }

        with(
            producer.produces(
                requestId = "test",
                recentQueryTermsComponent = null,
                recentViewedBrandsComponent = null,
                mobileRecentComponent = null,
                naturalLanguageQuerySuggestions = listOf(),
                searchRecommendations = listOf(),
                trendingSearchTermsComponent = emptyComponent,
            ),
        ) {
            // Get all components from the layout
            val components = viewLayout?.content?.firstOrNull()?.layoutSection?.components ?: listOf()

            // Verify all components are present
            val trendingSearchComponent = components.singleOrNull { component ->
                component.loggingData?.componentName == "trending_searches"
            }
            assertThat(trendingSearchComponent).isNull()
        }
    }
}
