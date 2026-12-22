package com.faire.layout

import com.faire.common.Token
import com.faire.common.TokenType.THEMATIC_IDEA
import com.faire.common.UrlFactory
import com.faire.common.applyIf
import com.faire.common.applyIfNotNull
import com.faire.proto.data.SearchRequestReferrer.SearchRequestReferrerType
import com.faire.proto.data.SeeMoreRecommenderType
import okhttp3.HttpUrl

private val SEE_MORE_TYPE: String = "seeMoreType"
private val SEE_MORE_MOBILE_APP_PAGE_TITLE: String = "title"

fun UrlFactory.searchPageUrl(
    query: String,
    disableSpellCheck: Boolean,
    noBrandsOffFaireQuery: Boolean = false,
    filterKeys: List<String>? = listOf(),
    refType: SearchRequestReferrerType? = null,
): HttpUrl {
    return retailerPortalPath("/search") {
        applyIf(disableSpellCheck) {
            addQueryParameter("doQuerySpellCheck", "false")
        }
        applyIf(noBrandsOffFaireQuery) {
            addQueryParameter("noBrandsOffFaireQuery", "true")
        }
        addQueryParameter("q", query)
        applyIfNotNull(filterKeys) {
            if (filterKeys!!.isNotEmpty()) {
                addQueryParameter("filters", filterKeys.joinToString(","))
            }
        }
        applyIfNotNull(refType) {
            addQueryParameter("refType", it.name)
        }
    }
}

fun UrlFactory.seeMorePageUrl(
    seeMoreRecommenderType: SeeMoreRecommenderType,
    isMobileApp: Boolean = false,
    pageTitle: String? = null,
): HttpUrl {
    return retailerPortalPath("/see-more") {
        addQueryParameter(SEE_MORE_TYPE, seeMoreRecommenderType.value.toString())
        if (isMobileApp && pageTitle != null) {
            addQueryParameter(SEE_MORE_MOBILE_APP_PAGE_TITLE, pageTitle)
        }
    }
}

fun UrlFactory.brandPage(
    brandToken: String,
    refType: SearchRequestReferrerType?,
): HttpUrl {
    return retailerPortalPath("/brand/$brandToken") {
        applyIfNotNull(refType) {
            addQueryParameter("refType", it.name)
        }
    }
}

fun UrlFactory.getThematicIdeaPageUrl(ideaToken: Token<THEMATIC_IDEA>): HttpUrl {
    return retailerPortalPath("/ideas/${ideaToken.id}")
}
