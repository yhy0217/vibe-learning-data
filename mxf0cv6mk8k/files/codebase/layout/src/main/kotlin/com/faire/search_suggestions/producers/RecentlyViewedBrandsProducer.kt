package com.faire.search_suggestions.producers

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.common.UrlFactory
import com.faire.common.getRelative
import com.faire.core.cache.WireCache
import com.faire.layout.brandPage
import com.faire.layout.persistence.DbBrand.Companion.getBrandsByTokens
import com.faire.layout.persistence.RetailerBrandVisitQueries
import com.faire.layout.server_driven_ui_converters.utils.SDUITextFactory
import com.faire.localization.StringTranslator
import com.faire.persistence.Transactor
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
import com.faire.search_suggestions.withInferredReferrer
import jakarta.inject.Inject
import jakarta.inject.Qualifier
import jakarta.inject.Singleton

private const val MAX_RECENT_RESULTS = 10

@Singleton
internal class RecentlyViewedBrandsProducer @Inject constructor(
    private val transactor: Transactor,
    private val wireCache: WireCache,
    private val urlFactoryBuilderProvider: UrlFactory.Builder.Provider,
    private val stringTranslator: StringTranslator,
) : Producer {
    @Produces
    fun produces(
        retailerToken: Token<RETAILER>,
    ): SearchSuggestionsComponent? {
        val brandTokens = transactor.callReplicaReadOnly { session ->
            RetailerBrandVisitQueries.getMostRecentVisitedBrandTokens(session, retailerToken, MAX_RECENT_RESULTS)
        }
        val brands = wireCache.getBrandsByTokens(brandTokens).values.toList()
        return if (brands.isEmpty()) {
            null
        } else {
            val urlFactory = urlFactoryBuilderProvider.get().build(viewOnTheWeb = true)
            SearchSuggestionsComponent(
                title = SDUITextFactory.createSDUIText(
                    content = stringTranslator.get("search_suggestions.empty_page.recently_viewed_brands"),
                    type = TextStyleType.PARAGRAPH,
                    decorators = listOf(TextDecorator.EMPHASIS),
                    textJustification = TextJustification.START,
                ),
                pills = brands.map { brand ->
                    SDUISearchSuggestionPillUtils.createPill(
                        variant = PillVariant.RECENT_BRAND,
                        thumbNailImageUrl = brand.profileImage?.url,
                        text = brand.name!!,
                        navigationAction = NavigateAction(
                            link = urlFactory.brandPage(
                                brandToken = brand.token!!,
                                refType = SearchRequestReferrerType.SUGGESTIONS_RECENT_BRANDS,
                            ).getRelative(),
                        ),
                        dismissRequest = DismissSearchSuggestionRequest(
                            dismissBrand = DismissSearchSuggestionRequest.DismissRecentBrand(
                                brandToken = brand.token,
                            ),
                        ),
                        eventId = brand.token!!,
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
    annotation class RecentViewedBrandsComponent
}
