package com.faire.layout.homepage

import com.faire.proto.data.LayoutElement
import jakarta.inject.Inject
import jakarta.inject.Named
import jakarta.inject.Singleton

@Singleton
class SeeMoreLayoutRecommenderUtils @Inject internal constructor(
    @Named("maxNumberOfTokensInCarousel") private val maxNumberOfTokensInCarousel: Int,
    @Named("maxNumberOfTokensInSeeMorePage") private val maxNumberOfTokensInSeeMorePage: Int,
    @Named("minNumberOfTokensInSeeMorePage") private val minNumberOfTokensInSeeMorePage: Int,
) {

    fun hasEnoughForSeeMorePage(tokenCount: Int): Boolean {
        return tokenCount >= minNumberOfTokensInSeeMorePage
    }

    /**
     * gets the maximum number of tokens for a layout element based on the display page
     */
    fun getMaxTokensForLayout(displayPage: LayoutElement.DisplayPage): Int {
        return if (displayPage == LayoutElement.DisplayPage.SEE_MORE_PAGE) {
            maxNumberOfTokensInSeeMorePage
        } else {
            maxNumberOfTokensInCarousel
        }
    }
}
