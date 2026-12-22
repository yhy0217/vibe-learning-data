package com.faire.search_suggestions.producers

import com.faire.layout.ComponentContainerDefinitionConverter
import com.faire.layout.SDUISectionFactory
import com.faire.layout.generateLayoutID
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.Component
import com.faire.proto.data.ComponentLoggingData
import com.faire.proto.data.ContentWidth
import com.faire.proto.data.DisplayPageType
import com.faire.proto.data.GetSearchSuggestionsEmptyPageResponse
import com.faire.proto.data.LayoutSection
import com.faire.proto.data.ResponsiveComponentLayoutConfig
import com.faire.proto.data.ResponsiveComponentLayoutConfigs
import com.faire.proto.data.ResponsiveSpacing
import com.faire.proto.data.SearchSuggestionResponse
import com.faire.proto.data.SearchSuggestionsComponent
import com.faire.proto.data.Section
import com.faire.proto.data.SectionLoggingData
import com.faire.proto.data.SectionStyle
import com.faire.proto.data.Spacing
import com.faire.proto.data.ViewLayout
import com.faire.proto.data.ViewLoggingData
import com.faire.proto.data.WebClientSize
import com.faire.search_suggestions.producers.MobileRecentItemsProducer.MobileRecentItemsComponent
import com.faire.search_suggestions.producers.RecentQueryTermsProducer.RecentQueryTermsComponent
import com.faire.search_suggestions.producers.RecentlyViewedBrandsProducer.RecentViewedBrandsComponent
import com.faire.search_suggestions.producers.TrendingSearchTermsProducer.TrendingSearchTermComponent
import com.faire.suggestions.SearchSuggestionsImpressionRecorder
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class SearchSuggestionsEmptyPageComponentsProducer @Inject constructor(
    private val searchSuggestionsImpressionRecorder: SearchSuggestionsImpressionRecorder,
) : Producer {
    @Produces
    fun produces(
        requestId: String,
        @RecentQueryTermsComponent recentQueryTermsComponent: SearchSuggestionsComponent?,
        @RecentViewedBrandsComponent recentViewedBrandsComponent: SearchSuggestionsComponent?,
        @MobileRecentItemsComponent mobileRecentComponent: SearchSuggestionsComponent?,
        trendingSearchTermsComponent: TrendingSearchTermComponent?,
        naturalLanguageQuerySuggestions: List<String>,
        searchRecommendations: List<SearchSuggestionResponse.SearchRecommendation>,
    ): GetSearchSuggestionsEmptyPageResponse {
        val brandsCount = recentViewedBrandsComponent?.pills?.size ?: 0
        val searchesCount = recentQueryTermsComponent?.pills?.size ?: 0
        val trendingCount = trendingSearchTermsComponent?.mobileAndTabletComponent?.pills?.size ?: 0
        searchSuggestionsImpressionRecorder.maybeRecordEmptyStateEvent(
            brandsCount = brandsCount,
            searchesCount = searchesCount,
            trendingCount = trendingCount,
        )
        searchSuggestionsImpressionRecorder.maybeRecordEmptyPageImpressions(
            requestId = requestId,
            pillGroups = listOfNotNull(
                recentQueryTermsComponent?.pills,
                recentViewedBrandsComponent?.pills,
                trendingSearchTermsComponent?.mobileAndTabletComponent?.pills,
            ),
        )

        var componentPositionCounter = 0
        val mobileRecentComponent = mobileRecentComponent?.let { component ->
            getSDUISearchSuggestionComponent(
                componentName = "recent_searches",
                componentPosition = componentPositionCounter++,
                requestId = requestId,
                searchSuggestionsComponent = component,
                viewports = listOf(
                    WebClientSize.MOBILE,
                    WebClientSize.TABLET,
                ),
            )
        }
        val recentSearchTermsComponent = recentQueryTermsComponent?.let { component ->
            getSDUISearchSuggestionComponent(
                componentName = "recent_searches",
                componentPosition = componentPositionCounter++,
                requestId = requestId,
                searchSuggestionsComponent = component,
                viewports = listOf(
                    WebClientSize.DESKTOP,
                    WebClientSize.XLARGE_DESKTOP,
                ),
            )
        }
        val recentVisitedBrandsComponent = recentViewedBrandsComponent?.let { component ->
            getSDUISearchSuggestionComponent(
                componentName = "recent_brands",
                componentPosition = componentPositionCounter++,
                requestId = requestId,
                searchSuggestionsComponent = component,
                viewports = listOf(
                    WebClientSize.DESKTOP,
                    WebClientSize.XLARGE_DESKTOP,
                ),
            )
        }
        // Only show trending searches if personalized suggestions are not present
        val (trendingSearchMobileComponent, trendingSearchDesktopComponent) =
            trendingSearchTermsComponent?.let { (mobileComponent, desktopComponent) ->
                Pair(
                    getSDUISearchSuggestionComponent(
                        componentName = "trending_searches",
                        componentPosition = componentPositionCounter++,
                        requestId = requestId,
                        searchSuggestionsComponent = mobileComponent,
                        viewports = listOf(
                            WebClientSize.MOBILE,
                            WebClientSize.TABLET,
                        ),
                    ),
                    getSDUISearchSuggestionComponent(
                        componentName = "trending_searches",
                        componentPosition = componentPositionCounter++,
                        requestId = requestId,
                        searchSuggestionsComponent = desktopComponent,
                        viewports = listOf(
                            WebClientSize.DESKTOP,
                            WebClientSize.XLARGE_DESKTOP,
                        ),
                    ),
                )
            } ?: Pair(null, null)

        return GetSearchSuggestionsEmptyPageResponse(
            suggestedNaturalLanguageSearchQueries = naturalLanguageQuerySuggestions,
            recommendedQueries = searchRecommendations,
            viewLayout = ViewLayout(
                loggingData = ViewLoggingData(
                    viewDisplayPage = DisplayPageType.SEARCH_SUGGESTIONS_EMPTY_PAGE,
                    requestId = requestId,
                ),
                content = listOf(
                    Section(
                        id = generateLayoutID(),
                        loggingData = SectionLoggingData(
                            sectionType = LayoutSection::class.java.simpleName,
                            sectionPosition = 0,
                        ),
                        style = SectionStyle(
                            responsiveHorizontalPadding = ResponsiveSpacing(mobileAndAbove = Spacing.R),
                        ),
                        isRequiredForInteractivity = true,
                        layoutSection = LayoutSection(
                            components = listOfNotNull(
                                mobileRecentComponent,
                                recentSearchTermsComponent,
                                recentVisitedBrandsComponent,
                                trendingSearchMobileComponent,
                                trendingSearchDesktopComponent,
                            ),
                            layout = SDUISectionFactory.createFlowLayout(
                                responsiveComponentLayoutConfigs = getResponsiveLayoutConfigs(
                                    components = listOfNotNull(
                                        mobileRecentComponent,
                                        recentSearchTermsComponent,
                                        recentVisitedBrandsComponent,
                                        trendingSearchMobileComponent,
                                        trendingSearchDesktopComponent,
                                    ),
                                    mobileRecentComponent = mobileRecentComponent,
                                    recentSearchTermsComponent = recentSearchTermsComponent,
                                    recentVisitedBrandsComponent = recentVisitedBrandsComponent,
                                    trendingSearchMobileComponent = trendingSearchMobileComponent,
                                    trendingSearchDesktopComponent = trendingSearchDesktopComponent,
                                ),
                                rowSpacing = ResponsiveSpacing(
                                    mobileAndAbove = Spacing.XS,
                                ),
                                columnSpacing = ResponsiveSpacing(
                                    mobileAndAbove = Spacing.SPACING_NONE,
                                    tabletAndAbove = Spacing.XXS,
                                    desktopAndAbove = Spacing.XS,
                                ),
                            ),
                        ),
                    ),
                ),
            ),
        )
    }

    private fun getSDUISearchSuggestionComponent(
        componentName: String,
        componentPosition: Int,
        requestId: String,
        searchSuggestionsComponent: SearchSuggestionsComponent,
        viewports: List<WebClientSize>,
    ): Component {
        return Component(
            id = generateLayoutID(),
            loggingData = ComponentLoggingData(
                componentType = SearchSuggestionsComponent::class.simpleName,
                componentName = componentName,
                componentPosition = componentPosition,
                requestId = requestId,
                componentContainerDefinition = ComponentContainerDefinitionConverter.getComponentContainerDefinition(
                    componentName,
                ),
            ),
            searchSuggestionsComponent = searchSuggestionsComponent,
            style = Component.ComponentStyle(
                topSpacing = Spacing.R,
                bottomSpacing = Spacing.SPACING_NONE,
                contentWidth = ContentWidth.DESKTOP_XLARGE,
            ),
            viewports = viewports,
            isRequiredForInteractivity = true,
        )
    }

    private fun getResponsiveLayoutConfigs(
        components: List<Component>,
        recentSearchTermsComponent: Component?,
        recentVisitedBrandsComponent: Component?,
        mobileRecentComponent: Component?,
        trendingSearchMobileComponent: Component?,
        trendingSearchDesktopComponent: Component?,
    ): ResponsiveComponentLayoutConfigs {
        // Helper function to create a layout config
        fun createConfig(
            component: Component,
            width: Float,
        ): ResponsiveComponentLayoutConfig = ResponsiveComponentLayoutConfig(
            componentIndex = components.indexOf(component),
            componentWidth = width,
        )

        // Mobile: Only show mobile component and ideas, all full width
        val mobileConfigs = buildList<ResponsiveComponentLayoutConfig> {
            mobileRecentComponent?.let { add(createConfig(it, 100f)) }
            trendingSearchMobileComponent?.let { add(createConfig(it, 100f)) }
        }

        // Desktop: Show recent queries and brands in full width
        val desktopConfigs = buildList<ResponsiveComponentLayoutConfig> {
            recentSearchTermsComponent?.let { add(createConfig(it, 100f)) }
            recentVisitedBrandsComponent?.let { add(createConfig(it, 100f)) }
            trendingSearchDesktopComponent?.let { add(createConfig(it, 100f)) }
        }

        return ResponsiveComponentLayoutConfigs(
            mobileAndAbove = mobileConfigs,
            tabletAndAbove = mobileConfigs, // Same layout as mobile
            desktopAndAbove = desktopConfigs,
            xLargeAndAbove = desktopConfigs, // Same layout as desktop
        )
    }
}
