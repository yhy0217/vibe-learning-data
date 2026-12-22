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
import com.faire.proto.data.SearchSuggestionPill.DismissSearchSuggestionRequest
import com.faire.proto.data.SearchSuggestionPill.PillVariant
import com.faire.proto.data.SearchSuggestionsComponent
import com.faire.proto.data.TextDecorator
import com.faire.proto.data.TextJustification
import com.faire.proto.data.TextStyleType
import com.faire.search.QuerySuggestionsClient
import com.faire.search_suggestions.withInferredReferrer
import jakarta.inject.Inject
import jakarta.inject.Qualifier
import jakarta.inject.Singleton

private const val MAX_RECENT_RESULTS = 10

@Singleton
internal class RecentQueryTermsProducer @Inject constructor(
    private val urlFactoryBuilderProvider: UrlFactory.Builder.Provider,
    private val querySuggestionsClient: QuerySuggestionsClient,
    private val stringTranslator: StringTranslator,
) : Producer {
    @Produces
    fun produces(): SearchSuggestionsComponent? {
        val recentSearchTerms = querySuggestionsClient.getRetailerRecentSearchTerms()
            .recentSearchTerms
            .take(MAX_RECENT_RESULTS)

        return if (recentSearchTerms.isEmpty()) {
            null
        } else {
            val urlFactory = urlFactoryBuilderProvider.get().build(viewOnTheWeb = true)
            SearchSuggestionsComponent(
                title = SDUITextFactory.createSDUIText(
                    content = stringTranslator.get("search_suggestions.empty_page.recent_searches"),
                    type = TextStyleType.PARAGRAPH,
                    decorators = listOf(TextDecorator.EMPHASIS),
                    textJustification = TextJustification.START,
                ),
                pills = recentSearchTerms.map { searchTerm ->
                    SDUISearchSuggestionPillUtils.createPill(
                        variant = PillVariant.RECENT_SEARCH,
                        thumbNailImageUrl = null,
                        text = searchTerm,
                        navigationAction = NavigateAction(
                            link = urlFactory.searchPageUrl(
                                query = searchTerm,
                                disableSpellCheck = false,
                                refType = SearchRequestReferrerType.SUGGESTIONS_RECENT_SEARCHES,
                            ).getRelative(),
                        ),
                        dismissRequest = DismissSearchSuggestionRequest(
                            dismissSearch = DismissSearchSuggestionRequest.DismissRecentSearch(
                                query = searchTerm,
                            ),
                        ),
                        eventId = searchTerm,
                    )
                }.withInferredReferrer(),
                responsivePillsConfig = ResponsiveInt(
                    mobileAndAbove = 4,
                    tabletAndAbove = 7,
                    desktopAndAbove = 10,
                    xLargeAndAbove = 10,
                ),
                variant = SearchSuggestionsComponent.SearchSuggestionVariant.FLOW_ROW,
            )
        }
    }

    /**
     * Denotes whether or not a value is produced for a [RecentQueryTermsComponent]
     */
    @Qualifier
    @Target(AnnotationTarget.VALUE_PARAMETER)
    @Retention(AnnotationRetention.RUNTIME)
    annotation class RecentQueryTermsComponent
}
