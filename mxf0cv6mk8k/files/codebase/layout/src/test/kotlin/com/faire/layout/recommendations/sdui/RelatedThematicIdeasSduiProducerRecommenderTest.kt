package com.faire.layout.recommendations.sdui

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.THEMATIC_IDEA
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.OnClickEventNames.THEMATIC_IDEA_PAGE_RELATED_IDEAS_CAROUSEL
import com.faire.layout.ProductForEnrichment
import com.faire.layout.server_driven_ui_converters.utils.SDUIComponentContainerFactory
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.TileBatch
import com.faire.localization.StringTranslator
import com.faire.proto.data.Component
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.Spacing
import com.faire.proto.data.ThematicIdeaPageLayoutRequest
import com.faire.retailers.thematic_ideas.ThematicIdeaData
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val TITLE = "More ideas for you"

@TagProductArea(ProductArea.RECOMMENDATIONS_INFRASTRUCTURE)
internal class RelatedThematicIdeasSduiProducerRecommenderTest {
    private val thematicIdeasSduiRecommendationService = mockk<ThematicIdeasSduiRecommendationService>()
    private val stringTranslator = mockk<StringTranslator>()

    private val retailerToken: Token<RETAILER> = "r_test".toToken()
    private val currentIdeaToken: Token<THEMATIC_IDEA> = Token.generate()
    private val context = mockk<LayoutCompilerContext>()

    private val recommender = RelatedThematicIdeasSduiProducerRecommender(
        thematicIdeasSduiRecommendationService = thematicIdeasSduiRecommendationService,
        stringTranslator = stringTranslator,
    )

    @BeforeEach
    fun setUp() {
        every { context.retailerTokenOptional } returns retailerToken
        every { context.request } returns ThematicIdeaPageLayoutRequest(ideaToken = currentIdeaToken.id)
        every { context.requestId } returns "test-request"
        every { context.platform } returns LayoutElement.Platform.WEB
        every { context.layoutCompiler } returns null
        every { stringTranslator.get(RelatedThematicIdeasSduiProducerRecommender.CAROUSEL_TITLE_STRING_KEY) } returns TITLE
    }

    @Test
    fun `produces returns null when there is no retailer token`() {
        every { context.retailerTokenOptional } returns null

        assertThat(recommender.produces(context)).isNull()
    }

    @Test
    fun `produces returns null when the request is not a thematic idea page request`() {
        every { context.request } returns null

        assertThat(recommender.produces(context)).isNull()
    }

    @Test
    fun `produces returns null when the request has no idea token`() {
        every { context.request } returns ThematicIdeaPageLayoutRequest(ideaToken = null)

        assertThat(recommender.produces(context)).isNull()
    }

    @Test
    fun `produces returns null when the idea token is not a valid thematic idea token`() {
        every { context.request } returns ThematicIdeaPageLayoutRequest(ideaToken = "not-a-token")

        assertThat(recommender.produces(context)).isNull()
    }

    @Test
    fun `produces returns null when the retailer has no other eligible ideas`() {
        every {
            thematicIdeasSduiRecommendationService.getThematicIdeas(retailerToken, excludedIdeas = setOf(currentIdeaToken))
        } returns listOf()

        assertThat(recommender.produces(context)).isNull()
    }

    @Test
    fun `produces excludes the currently viewed idea and returns the rest`() {
        val ideas = listOf(idea())
        every {
            thematicIdeasSduiRecommendationService.getThematicIdeas(retailerToken, excludedIdeas = setOf(currentIdeaToken))
        } returns ideas

        val updated = recommender.produces(context) as? RelatedThematicIdeasSduiData

        assertThat(updated).isNotNull()
        assertThat(updated!!.ideas).isEqualTo(ideas)
        assertThat(updated.onClickEventName).isEqualTo(THEMATIC_IDEA_PAGE_RELATED_IDEAS_CAROUSEL)
        assertThat(updated.recoveryKeys).containsExactlyElementsOf(
            ideas.flatMap { it.productTokens }.map { ProductForEnrichment(token = it) },
        )
    }

    @Test
    fun `convert builds the related ideas carousel`() {
        val ideas = listOf(idea())
        val recoveryKeys = ideas.flatMap { it.productTokens }.map { ProductForEnrichment(token = it) }
        val data = RelatedThematicIdeasSduiData(
            onClickEventName = THEMATIC_IDEA_PAGE_RELATED_IDEAS_CAROUSEL,
            ideas = ideas,
            recoveryKeys = recoveryKeys,
        )
        val carouselComponent = Component()
        every { context.getEffectiveRecoveryKeys(data) } returns recoveryKeys
        every {
            thematicIdeasSduiRecommendationService.buildThematicIdeasCarousel(
                context = context,
                ideas = ideas,
                productKeys = recoveryKeys,
                batch = any(),
                title = TITLE,
                componentName = THEMATIC_IDEA_PAGE_RELATED_IDEAS_CAROUSEL,
                componentContainerData = null,
                componentContainerStyle = SDUIComponentContainerFactory.ComponentContainerStyleSpec(
                    verticalSpacing = SDUIComponentContainerFactory.VerticalSpacing.SimpleSpacing(
                        topSpacing = Spacing.L,
                        bottomSpacing = Spacing.XL,
                    ),
                    horizontalSpacing = ThematicIdeaPageContainerStyleResolver.relatedIdeasHorizontalSpacing(false),
                    contentWidth = ThematicIdeaPageContainerStyleResolver.contentWidth(false),
                ),
            )
        } returns listOf(carouselComponent)

        val result = recommender.convert(context = context, data = data, batch = mockk<TileBatch>())

        assertThat(result).containsExactly(carouselComponent)
    }

    @Test
    fun `convert uses XL top spacing on the related ideas carousel on mobile app`() {
        every { context.platform } returns LayoutElement.Platform.APP
        val ideas = listOf(idea())
        val data = RelatedThematicIdeasSduiData(
            onClickEventName = THEMATIC_IDEA_PAGE_RELATED_IDEAS_CAROUSEL,
            ideas = ideas,
        )
        val carouselComponent = Component()
        every { context.getEffectiveRecoveryKeys(data) } returns data.recoveryKeys
        every {
            thematicIdeasSduiRecommendationService.buildThematicIdeasCarousel(
                context = context,
                ideas = ideas,
                productKeys = any(),
                batch = any(),
                title = TITLE,
                componentName = THEMATIC_IDEA_PAGE_RELATED_IDEAS_CAROUSEL,
                componentContainerData = null,
                componentContainerStyle = SDUIComponentContainerFactory.ComponentContainerStyleSpec(
                    verticalSpacing = SDUIComponentContainerFactory.VerticalSpacing.SimpleSpacing(
                        topSpacing = Spacing.XL,
                        bottomSpacing = Spacing.XL,
                    ),
                    horizontalSpacing = ThematicIdeaPageContainerStyleResolver.relatedIdeasHorizontalSpacing(true),
                    contentWidth = ThematicIdeaPageContainerStyleResolver.contentWidth(true),
                ),
            )
        } returns listOf(carouselComponent)

        val result = recommender.convert(context = context, data = data, batch = mockk<TileBatch>())

        assertThat(result).containsExactly(carouselComponent)
    }

    private fun idea(): ThematicIdeaData = ThematicIdeaData(
        token = Token.generate<THEMATIC_IDEA>(),
        retailerToken = retailerToken,
        name = "Cozy Autumn Picks",
        description = "Warm up your shelves",
        productTokens = listOf(Token.generate<PRODUCT>()),
        rank = 1,
    )
}
