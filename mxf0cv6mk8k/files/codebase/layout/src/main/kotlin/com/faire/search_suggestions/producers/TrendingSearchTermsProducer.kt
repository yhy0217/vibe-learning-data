package com.faire.search_suggestions.producers

import com.faire.common.UrlFactory
import com.faire.common.getRelative
import com.faire.layout.searchPageUrl
import com.faire.layout.server_driven_ui_converters.utils.SDUITextFactory
import com.faire.localization.StringTranslator
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.NavigateAction
import com.faire.proto.data.ResponsiveInt
import com.faire.proto.data.SearchRequestReferrer.SearchRequestReferrerType
import com.faire.proto.data.SearchSuggestionPill.PillVariant
import com.faire.proto.data.SearchSuggestionResponse
import com.faire.proto.data.SearchSuggestionsComponent
import com.faire.proto.data.TextDecorator
import com.faire.proto.data.TextJustification
import com.faire.proto.data.TextStyleType
import com.faire.search_suggestions.withInferredReferrer
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class TrendingSearchTermsProducer @Inject constructor(
    private val urlFactoryBuilderProvider: UrlFactory.Builder.Provider,
    private val stringTranslator: StringTranslator,
) : Producer {
    @Produces
    fun produces(
        searchRecommendations: List<SearchSuggestionResponse.SearchRecommendation>,
    ): TrendingSearchTermComponent? {
        if (searchRecommendations.isEmpty()) return null

        val urlFactory = urlFactoryBuilderProvider.get().build(viewOnTheWeb = true)

        val mobileAndTabletComponent = buildSearchSuggestionsComponent(
            searchRecommendations = searchRecommendations,
            urlFactory = urlFactory,
            responsePillsConfig = ResponsiveInt(
                mobileAndAbove = 4,
                tabletAndAbove = 7,
            ),
            variant = SearchSuggestionsComponent.SearchSuggestionVariant.COLUMN,
        )
        val desktopAndAboveComponent = buildSearchSuggestionsComponent(
            searchRecommendations = searchRecommendations,
            urlFactory = urlFactory,
            responsePillsConfig = ResponsiveInt(
                desktopAndAbove = 10,
                xLargeAndAbove = 10,
            ),
            variant = SearchSuggestionsComponent.SearchSuggestionVariant.FLOW_ROW,
        )
        return TrendingSearchTermComponent(
            mobileAndTabletComponent = mobileAndTabletComponent,
            desktopAndAboveComponent = desktopAndAboveComponent,
        )
    }

    private fun buildSearchSuggestionsComponent(
        searchRecommendations: List<SearchSuggestionResponse.SearchRecommendation>,
        urlFactory: UrlFactory,
        responsePillsConfig: ResponsiveInt,
        variant: SearchSuggestionsComponent.SearchSuggestionVariant,
    ): SearchSuggestionsComponent {
        return SearchSuggestionsComponent(
            title = SDUITextFactory.createSDUIText(
                content = stringTranslator.get("layout.trending_searches.main"),
                type = TextStyleType.PARAGRAPH,
                decorators = listOf(TextDecorator.EMPHASIS),
                textJustification = TextJustification.START,
            ),
            pills = searchRecommendations.map { searchRec ->
                SDUISearchSuggestionPillUtils.createPill(
                    variant = PillVariant.TRENDING_SEARCH,
                    thumbNailImageUrl = searchRec.image?.url,
                    text = searchRec.name!!,
                    navigationAction = NavigateAction(
                        link = urlFactory.searchPageUrl(
                            query = searchRec.name!!,
                            disableSpellCheck = false,
                            refType = SearchRequestReferrerType.SUGGESTIONS_TRENDING_SEARCHES,
                        ).getRelative(),
                    ),
                    dismissRequest = null,
                    eventId = searchRec.name!!,
                )
            }.withInferredReferrer(),
            responsivePillsConfig = responsePillsConfig,
            variant = variant,
        )
    }

    data class TrendingSearchTermComponent(
        val mobileAndTabletComponent: SearchSuggestionsComponent,
        val desktopAndAboveComponent: SearchSuggestionsComponent,
    )
}
