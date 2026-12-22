package com.faire.layout.homepage

import com.faire.common.UrlFactory
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.session.RequestInformation
import com.faire.layout.seeMorePageUrl
import com.faire.layout.translator.LayoutElementTranslator
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.SeeMoreRecommenderType
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Utility class for layout recommenders.
 */
@Singleton
class LayoutRecommenderUtils @Inject internal constructor(
    private val layoutElementTranslator: LayoutElementTranslator,
    private val urlFactoryBuilderProvider: UrlFactory.Builder.Provider,
    private val seeMoreLayoutRecommenderUtils: SeeMoreLayoutRecommenderUtils,
    private val actionScopedRequestInformation: ActionScopedOptional<RequestInformation>,
) {

    fun maybeAdjustLayoutElementForSeeMore(
        layoutElement: LayoutElement,
        seeMoreRecommenderType: SeeMoreRecommenderType,
    ): LayoutElement {
        val ctaData = getSeeMoreCtaAndLink(
            seeMoreRecommenderType = seeMoreRecommenderType,
            isMobileApp = actionScopedRequestInformation.getIfInScope()?.isMobileApp == true,
            title = layoutElementTranslator.translateSingleString(layoutElement.mainText),
        )

        // if retailer does not have adequate tokens or valid cta, do not show the see more cta
        if (!seeMoreLayoutRecommenderUtils.hasEnoughForSeeMorePage(layoutElement.tokens.size) ||
            ctaData.ctaLink == null ||
            ctaData.ctaText == null
        ) {
            return layoutElement.copy(
                ctaText = null,
                ctaLink = null,
            )
        }

        return layoutElement.copy(
            ctaLink = ctaData.ctaLink,
            ctaText = ctaData.ctaText,
        )
    }

    /**
     * Resolves the "see all" CTA text + link for a see-more carousel without fabricating a
     * [LayoutElement]. Mirrors [maybeAdjustLayoutElementForSeeMore]'s gating: returns empty CTA data
     * when there are fewer than the see-more minimum tokens.
     */
    fun getSeeMoreCta(
        seeMoreRecommenderType: SeeMoreRecommenderType,
        tokenCount: Int,
        title: String?,
    ): CtaData {
        if (!seeMoreLayoutRecommenderUtils.hasEnoughForSeeMorePage(tokenCount)) {
            return CtaData(ctaText = null, ctaLink = null)
        }
        return getSeeMoreCtaAndLink(
            seeMoreRecommenderType = seeMoreRecommenderType,
            isMobileApp = actionScopedRequestInformation.getIfInScope()?.isMobileApp == true,
            title = layoutElementTranslator.translateSingleString(title),
        )
    }

    private fun getSeeMoreCtaAndLink(
        seeMoreRecommenderType: SeeMoreRecommenderType,
        isMobileApp: Boolean,
        title: String? = null,
    ): CtaData {
        val ctaLink = getSeeMoreCtaLink(seeMoreRecommenderType, isMobileApp, title)

        return CtaData(
            ctaText = layoutElementTranslator.get("layout.server_driven_ui.shop_all"),
            ctaLink = ctaLink,
        )
    }

    private fun getSeeMoreCtaLink(
        seeMoreRecommenderType: SeeMoreRecommenderType,
        isMobileApp: Boolean,
        title: String? = null,
    ): String {
        val urlFactory = urlFactoryBuilderProvider.get().build(viewOnTheWeb = true)
        return urlFactory.seeMorePageUrl(
            seeMoreRecommenderType = seeMoreRecommenderType,
            isMobileApp = isMobileApp,
            pageTitle = title,
        ).toString()
    }

    data class CtaData(
        val ctaText: String?,
        val ctaLink: String?,
    )

    companion object {
        const val MAX_TOKENS_TO_STORE_IN_DYNAMO_FOR_SEE_MORE = 100
    }
}
