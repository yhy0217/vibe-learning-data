package com.faire.brand_page_search_suggestions.producers

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.UrlFactory
import com.faire.common.getRelative
import com.faire.common.toToken
import com.faire.images.to1x1Image
import com.faire.layout.product_page.BrandPageSearchContextFactory
import com.faire.layout.selectProductPrimaryImage
import com.faire.layout.server_driven_ui_converters.utils.SDUIImageFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUIQueryHighlightedTextFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUIQueryHighlightedTextFactory.EmphasisTarget.NON_MATCHED_QUERY
import com.faire.proto.data.Action
import com.faire.proto.data.BrandPageSearchSuggestionsResponse.Suggestion.ProductSuggestionSource
import com.faire.proto.data.DismissSearchSuggestionRequest
import com.faire.proto.data.DismissSearchSuggestionRequest.DismissRecentBrandPageSearch
import com.faire.proto.data.GetBrandPageSearchSuggestionsSduiResponse.Suggestion
import com.faire.proto.data.LayoutProduct
import com.faire.proto.data.NavigateAction
import com.faire.proto.data.Radius
import com.faire.proto.data.SearchRequestReferrer
import com.faire.proto.data.SearchRequestReferrer.SearchRequestReferrerType
import com.faire.proto.data.SearchSuggestionItem
import com.faire.proto.data.SearchSuggestionItem.ItemVariant
import com.faire.search.FaireSourceSuggestionCorpus
import jakarta.inject.Inject
import jakarta.inject.Singleton
import okhttp3.HttpUrl

@Singleton
internal class BrandPageSearchSuggestionItemFactory @Inject constructor(
    private val urlFactoryBuilderProvider: UrlFactory.Builder.Provider,
) {
    fun createQueryItems(
        brandToken: Token<BRAND>,
        suggestions: List<Suggestion>,
        query: String,
        variant: ItemVariant,
        referrer: SearchRequestReferrer?,
        dismissable: Boolean,
    ): List<SearchSuggestionItem> {
        val urlFactory = urlFactoryBuilderProvider.get().build(viewOnTheWeb = true)
        val referrerRequestId = referrer?.referrerRequestId
        val referrerType = referrer?.referrerType?.name
        return suggestions.mapNotNull { suggestion ->
            val suggestionQuery = suggestion.query ?: return@mapNotNull null
            val link = querySuggestionUrl(
                urlFactory = urlFactory,
                brandToken = brandToken,
                suggestionQuery = suggestionQuery,
                referrerRequestId = referrerRequestId,
                referrerType = referrerType,
            ).getRelative()
            SearchSuggestionItem(
                variant = variant,
                surfaceToken = variant.toQueryReferrerType(brandToken),
                text = SDUIQueryHighlightedTextFactory.createSegmentedSuggestionText(
                    suggestionText = suggestionQuery,
                    query = query,
                    emphasisTarget = NON_MATCHED_QUERY,
                ),
                actions = listOf(
                    Action(
                        NavigateAction(link = link),
                    ),
                ),
                dismissRequest = if (dismissable) {
                    DismissSearchSuggestionRequest(
                        dismissBrandPageSearch = DismissRecentBrandPageSearch(
                            brandToken = brandToken.id,
                            query = suggestionQuery,
                        ),
                    )
                } else {
                    null
                },
                eventId = suggestionQuery,
            )
        }
    }

    fun createProductItems(
        brandToken: Token<BRAND>,
        suggestions: List<Suggestion>,
        products: Map<Token<PRODUCT>, LayoutProduct>,
        capitalizedNames: Map<Token<PRODUCT>, String>,
        query: String,
        referrer: SearchRequestReferrer?,
    ): List<SearchSuggestionItem> {
        if (suggestions.isEmpty()) return listOf()

        val urlFactory = urlFactoryBuilderProvider.get().build(viewOnTheWeb = true)
        val referrerRequestId = referrer?.referrerRequestId
        val referrerType = referrer?.referrerType?.name
        return suggestions.mapNotNull { suggestion ->
            val productToken = suggestion.productToken?.takeIf { it.isNotBlank() }
                ?.toToken<PRODUCT>()
                ?: return@mapNotNull null
            val product = products[productToken] ?: return@mapNotNull null
            val imageUrl = product.selectProductPrimaryImage()?.to1x1Image()?.optimizedUrl
            val image = imageUrl?.let { imageUrlForSdui ->
                SDUIImageFactory.createSDUIImage(
                    url = imageUrlForSdui,
                    altText = "",
                    cornerRadius = Radius.RADIUS_S,
                )
            }
            val name = capitalizedNames[productToken]
                ?: product.name
                ?: product.machineTranslatedEnglishName
                ?: ""
            val builder = urlFactory.productPage(productToken)
                .newBuilder()
                .addQueryParameter("refB", brandToken.id)
                .addQueryParameter(
                    BrandPageSearchContextFactory.BRAND_SEARCH_ORIGIN_PARAM,
                    BrandPageSearchContextFactory.SUGGESTIONS_ORIGIN_PARAM_VALUE,
                )
            val brandSearchQuery = BrandPageProductLinkQueryResolver.resolve(query, name)
            if (brandSearchQuery.isNotBlank()) {
                builder.addQueryParameter("bQ", brandSearchQuery)
            }
            if (!referrerRequestId.isNullOrBlank()) {
                builder.addQueryParameter("refReqId", referrerRequestId)
            }
            if (!referrerType.isNullOrBlank()) {
                builder.addQueryParameter("refType", referrerType)
            }
            SearchSuggestionItem(
                variant = ItemVariant.PRODUCT,
                surfaceToken = suggestion.productSuggestionSource?.toProductReferrerType(brandToken),
                image = image,
                text = SDUIQueryHighlightedTextFactory.createSegmentedSuggestionText(
                    suggestionText = name,
                    query = query,
                    emphasisTarget = NON_MATCHED_QUERY,
                ),
                actions = listOf(
                    Action(
                        NavigateAction(
                            link = builder.build().getRelative(),
                        ),
                    ),
                ),
                dismissRequest = null,
                eventId = productToken.id,
            )
        }
    }
}

private fun querySuggestionUrl(
    urlFactory: UrlFactory,
    brandToken: Token<BRAND>,
    suggestionQuery: String,
    referrerRequestId: String?,
    referrerType: String?,
): HttpUrl {
    if (FaireSourceSuggestionCorpus.isFaireSource(brandToken)) {
        return urlFactory.faireSourceShopPage()
            .newBuilder()
            .addQueryParameter("query", suggestionQuery)
            .build()
    }

    val builder = urlFactory.brandPage(brandToken)
        .newBuilder()
        .addQueryParameter("fc", "true")
        .addQueryParameter("q", suggestionQuery)
    if (!referrerRequestId.isNullOrBlank()) {
        builder.addQueryParameter("refReqId", referrerRequestId)
    }
    if (!referrerType.isNullOrBlank()) {
        builder.addQueryParameter("refType", referrerType)
    }
    return builder.build()
}

private fun ItemVariant.toQueryReferrerType(brandToken: Token<BRAND>): SearchRequestReferrerType {
    val isFaireSource = FaireSourceSuggestionCorpus.isFaireSource(brandToken)
    return when (this) {
        ItemVariant.RECENT_SEARCH -> if (isFaireSource) {
            SearchRequestReferrerType.FAIRE_SOURCE_SHOP_SEARCH_RECENT_SEARCHES
        } else {
            SearchRequestReferrerType.BRAND_PAGE_SEARCH_RECENT_SEARCHES
        }
        ItemVariant.SUGGESTED_SEARCH -> if (isFaireSource) {
            SearchRequestReferrerType.FAIRE_SOURCE_SHOP_SEARCH_TOP_SEARCHES
        } else {
            SearchRequestReferrerType.BRAND_PAGE_SEARCH_TOP_SEARCHES
        }
        ItemVariant.PRODUCT,
        ItemVariant.RECENT_BRAND,
        ItemVariant.ITEM_VARIANT_UNKNOWN,
        -> SearchRequestReferrerType.SEARCH_REQUEST_REFERRER_TYPE_UNKNOWN
    }
}

private fun ProductSuggestionSource.toProductReferrerType(brandToken: Token<BRAND>): SearchRequestReferrerType {
    val isFaireSource = FaireSourceSuggestionCorpus.isFaireSource(brandToken)
    return when (this) {
        ProductSuggestionSource.RECENTLY_VIEWED -> if (isFaireSource) {
            SearchRequestReferrerType.FAIRE_SOURCE_SHOP_SEARCH_RECENTLY_VIEWED_PRODUCTS
        } else {
            SearchRequestReferrerType.BRAND_PAGE_SEARCH_RECENTLY_VIEWED_PRODUCTS
        }
        ProductSuggestionSource.PREVIOUSLY_ORDERED -> if (isFaireSource) {
            SearchRequestReferrerType.FAIRE_SOURCE_SHOP_SEARCH_PREVIOUSLY_ORDERED_PRODUCTS
        } else {
            SearchRequestReferrerType.BRAND_PAGE_SEARCH_PREVIOUSLY_ORDERED_PRODUCTS
        }
        ProductSuggestionSource.BESTSELLER -> if (isFaireSource) {
            SearchRequestReferrerType.FAIRE_SOURCE_SHOP_SEARCH_BESTSELLER_PRODUCTS
        } else {
            SearchRequestReferrerType.BRAND_PAGE_SEARCH_BESTSELLER_PRODUCTS
        }
        ProductSuggestionSource.TYPEAHEAD -> if (isFaireSource) {
            SearchRequestReferrerType.FAIRE_SOURCE_SHOP_SEARCH_PRODUCTS_AUTOCOMPLETE
        } else {
            SearchRequestReferrerType.BRAND_PAGE_SEARCH_PRODUCTS_AUTOCOMPLETE
        }
        ProductSuggestionSource.PRODUCT_SUGGESTION_SOURCE_UNKNOWN ->
            SearchRequestReferrerType.SEARCH_REQUEST_REFERRER_TYPE_UNKNOWN
    }
}
