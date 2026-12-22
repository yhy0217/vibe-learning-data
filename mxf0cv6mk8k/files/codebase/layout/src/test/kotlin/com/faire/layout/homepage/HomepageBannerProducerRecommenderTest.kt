package com.faire.layout.homepage

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.core.session.SessionData
import com.faire.layout.UnimplementedLayoutCompilerContext
import com.faire.layout_compiler.TileBatch
import com.faire.proto.data.HomepageBannerCarouselComponent
import com.faire.proto.data.Spacing
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
internal class HomepageBannerProducerRecommenderTest {
    private val requestInformation = mockk<RequestInformation>(relaxed = true)
    private val actionScopedRequestInformation = mockk<ActionScopedOptional<RequestInformation>> {
        every { getIfInScope() } returns requestInformation
    }
    private val homepageBannerDataResolver = mockk<HomepageBannerDataResolver>()

    private val retailerToken = Token.generate<RETAILER>()

    private val producer = HomepageBannerProducerRecommender(
        actionScopedRequestInformation = actionScopedRequestInformation,
        homepageBannerDataResolver = homepageBannerDataResolver,
    )

    private fun compilerContext(): UnimplementedLayoutCompilerContext {
        val contextRetailerToken = retailerToken
        val session = mockk<SessionData>(relaxed = true)
        every { session.retailerToken } returns contextRetailerToken
        return object : UnimplementedLayoutCompilerContext() {
            override val sessionData: SessionData = session
            override val retailerTokenOptional: Token<RETAILER>? = contextRetailerToken
        }
    }

    @Test
    fun `produces returns data tagged with the recommender class name`() {
        val context = compilerContext()
        every { homepageBannerDataResolver.resolveBannerData(context) } returns
            BannerCarouselUpdatedData(items = listOf(HomepageBannerCarouselComponent.HomepageBannerItem()))

        val result = producer.produces(context)

        assertThat(result?.recommenderClassName).isEqualTo("HomepageBannerProducerRecommender")
    }

    @Test
    fun `convert builds a carousel component named for the homepage banner carousel`() {
        every { requestInformation.isMobileApp } returns false

        val result = producer.convert(
            context = compilerContext(),
            data = BannerCarouselUpdatedData(items = listOf(HomepageBannerCarouselComponent.HomepageBannerItem())),
            batch = mockk<TileBatch>(relaxed = true),
        )

        val component = result.single()
        assertThat(component.homepageBannerCarouselComponent).isNotNull()
        assertThat(component.style!!.responsiveHorizontalSpacing!!.tabletAndAbove).isEqualTo(Spacing.XXL)
    }

    @Test
    fun `convert uses no horizontal spacing on mobile apps`() {
        every { requestInformation.isMobileApp } returns true

        val result = producer.convert(
            context = compilerContext(),
            data = BannerCarouselUpdatedData(items = listOf(HomepageBannerCarouselComponent.HomepageBannerItem())),
            batch = mockk<TileBatch>(relaxed = true),
        )

        assertThat(result.single().style!!.responsiveHorizontalSpacing!!.tabletAndAbove).isEqualTo(Spacing.SPACING_NONE)
    }
}
