package com.faire.layout.homepage

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.LayoutElement
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
internal class SeeMoreLayoutRecommenderUtilsTest {
    @Test
    fun `getMaxTokensForLayout returns maxNumberOfTokensInSeeMorePage for SEE_MORE_PAGE`() {
        val utils = makeUtils(maxSeeMore = 42)
        val result = utils.getMaxTokensForLayout(LayoutElement.DisplayPage.SEE_MORE_PAGE)
        assertThat(result).isEqualTo(42)
    }

    @Test
    fun `getMaxTokensForLayout returns maxNumberOfTokensInCarousel for non-SEE_MORE_PAGE`() {
        val utils = makeUtils(maxCarousel = 99)
        val result = utils.getMaxTokensForLayout(LayoutElement.DisplayPage.HOMEPAGE)
        assertThat(result).isEqualTo(99)
    }

    @Test
    fun `hasEnoughForSeeMorePage is true from the injected minimum`() {
        val utils = makeUtils(min = 123)
        assertThat(utils.hasEnoughForSeeMorePage(122)).isFalse()
        assertThat(utils.hasEnoughForSeeMorePage(123)).isTrue()
    }

    @Test
    fun `constructor-injected values are respected`() {
        val utils = makeUtils(min = 1, maxCarousel = 2, maxSeeMore = 3)
        assertThat(utils.hasEnoughForSeeMorePage(1)).isTrue()
        assertThat(utils.getMaxTokensForLayout(LayoutElement.DisplayPage.SEE_MORE_PAGE)).isEqualTo(3)
        assertThat(utils.getMaxTokensForLayout(LayoutElement.DisplayPage.HOMEPAGE)).isEqualTo(2)
    }

    private fun makeUtils(
        min: Int = 5,
        maxCarousel: Int = 6,
        maxSeeMore: Int = 7,
    ): SeeMoreLayoutRecommenderUtils = SeeMoreLayoutRecommenderUtils(
        maxNumberOfTokensInCarousel = maxCarousel,
        maxNumberOfTokensInSeeMorePage = maxSeeMore,
        minNumberOfTokensInSeeMorePage = min,
    )
}
