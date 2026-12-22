package com.faire.layout.see_more.recommenders

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.layout.OnClickEventNames.SEE_MORE_POPULAR_WITH_STORES_LIKE_YOURS
import com.faire.layout.homepage.SeeMoreLayoutRecommenderUtils
import com.faire.layout.product_tiles.presentation.RenderableProductTileAdaptorResolver
import com.faire.layout.recommendations.PopularWithStoreLikeYourRecommendationService
import com.faire.layout.recommendations.sdui.RecommenderProductTileResolver
import com.faire.layout.recommendations.sdui.testRecommenderProductGridBuilder
import com.faire.layout.see_more.SeeMoreProductGridBuilder
import com.faire.layout.see_more.SeeMoreSduiData
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.proto.data.LayoutElement
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SEE_MORE_PAGE)
internal class SeeMorePopularWithStoresLikeYoursSduiProducerRecommenderTest {

    private val popularWithStoreLikeYourRecommendationService = mockk<PopularWithStoreLikeYourRecommendationService>()
    private val seeMoreLayoutRecommenderUtils = SeeMoreLayoutRecommenderUtils(
        maxNumberOfTokensInCarousel = 5,
        maxNumberOfTokensInSeeMorePage = 5,
        minNumberOfTokensInSeeMorePage = 3,
    )
    private val context = mockk<LayoutCompilerContext>()
    private val requestInformationProvider = mockk<ActionScopedOptional<RequestInformation>>(relaxed = true)

    private val retailerToken: Token<RETAILER> = "r_test".toToken()

    private lateinit var recommender: SeeMorePopularWithStoresLikeYoursSduiProducerRecommender

    @BeforeEach
    fun setUp() {
        recommender = SeeMorePopularWithStoresLikeYoursSduiProducerRecommender(
            seeMoreProductGridBuilder = SeeMoreProductGridBuilder(
                productGridBuilder = testRecommenderProductGridBuilder(
                    tileResolver = mockk<RecommenderProductTileResolver>(),
                    requestInformationProvider = requestInformationProvider,
                ),
                requestInformationProvider = requestInformationProvider,
                renderableTileAdaptorResolver = mockk<RenderableProductTileAdaptorResolver>(),
            ),
            popularWithStoreLikeYourRecommendationService = popularWithStoreLikeYourRecommendationService,
            seeMoreLayoutRecommenderUtils = seeMoreLayoutRecommenderUtils,
            stringTranslator = mockk(relaxed = true),
        )

        every { context.retailerTokenOptional } returns retailerToken
        every { context.displayPage } returns LayoutElement.DisplayPage.SEE_MORE_PAGE
        every { context.layoutCompiler } returns null
    }

    @Test
    fun `requests without a retailer get no page`() {
        every { context.retailerTokenOptional } returns null

        assertThat(recommender.produces(context)).isNull()
    }

    @Test
    fun `fewer than min tokens returns null`() {
        every {
            popularWithStoreLikeYourRecommendationService.resolveSeeMoreProductRecommendations(retailerToken)
        } returns products(2)

        assertThat(recommender.produces(context)).isNull()
    }

    @Test
    fun `caps tokens at the see-more maximum`() {
        val tokens = products(8)
        every {
            popularWithStoreLikeYourRecommendationService.resolveSeeMoreProductRecommendations(retailerToken)
        } returns tokens

        val result = recommender.produces(context) as? SeeMoreSduiData

        assertThat(result!!.onClickEventName).isEqualTo(SEE_MORE_POPULAR_WITH_STORES_LIKE_YOURS)
        assertThat(result.recoveryKeys.map { it.token }).containsExactlyElementsOf(tokens.take(5))
    }

    private fun products(count: Int): List<Token<PRODUCT>> = List(count) { "p$it".toToken<PRODUCT>() }
}
