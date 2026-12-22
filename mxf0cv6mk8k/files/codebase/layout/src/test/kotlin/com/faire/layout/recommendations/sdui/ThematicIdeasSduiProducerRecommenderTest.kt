package com.faire.layout.recommendations.sdui

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.THEMATIC_IDEA
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.layout.OnClickEventNames.THEMATIC_IDEAS_CAROUSEL
import com.faire.layout.ProductForEnrichment
import com.faire.layout.UnimplementedLayoutCompilerContext
import com.faire.layout.server_driven_ui_converters.utils.SDUIComponentContainerFactory
import com.faire.layout.thematic_ideas.ThematicIdeasRetailerEligibilityResolver
import com.faire.layout_compiler.ComponentType
import com.faire.layout_compiler.TileBatch
import com.faire.localization.StringTranslator
import com.faire.proto.data.Action
import com.faire.proto.data.AssignSettingAction
import com.faire.proto.data.Component
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.ResponsiveSpacing
import com.faire.proto.data.Spacing
import com.faire.proto.layout.LayoutRetailer
import com.faire.retailers.thematic_ideas.ThematicIdeaData
import com.faire.search.thematic_ideas.ThematicIdeasSetting.THEMATIC_IDEAS_HUB_260819
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val TITLE = "Ideas for you"
private const val RETAILER_CREATED_AT_MILLIS = 1_000L

@TagProductArea(ProductArea.RECOMMENDATIONS_INFRASTRUCTURE)
internal class ThematicIdeasSduiProducerRecommenderTest {
    private val thematicIdeasSduiRecommendationService = mockk<ThematicIdeasSduiRecommendationService>()
    private val stringTranslator = mockk<StringTranslator>()
    private val settings = mockk<Settings>()
    private val retailerEligibilityResolver = mockk<ThematicIdeasRetailerEligibilityResolver>()

    private val retailerToken: Token<RETAILER> = "r_test".toToken()

    private val recommender = ThematicIdeasSduiProducerRecommender(
        thematicIdeasSduiRecommendationService = thematicIdeasSduiRecommendationService,
        stringTranslator = stringTranslator,
        settings = settings,
        retailerEligibilityResolver = retailerEligibilityResolver,
    )

    init {
        every { stringTranslator.get(ThematicIdeasSduiProducerRecommender.CAROUSEL_TITLE_STRING_KEY) } returns TITLE
        every { retailerEligibilityResolver.isCreatedAtEligible(RETAILER_CREATED_AT_MILLIS) } returns true
    }

    private fun compilerContext(
        sessionRetailerToken: Token<RETAILER>? = retailerToken,
        platform: LayoutElement.Platform? = null,
        isImpersonating: Boolean = false,
    ): UnimplementedLayoutCompilerContext {
        val session = mockk<SessionData>(relaxed = true)
        every { session.retailerToken } returns sessionRetailerToken
        every { session.isImpersonating } returns isImpersonating
        val context = object : UnimplementedLayoutCompilerContext() {
            override val sessionData: SessionData = session
            override val retailerTokenOptional: Token<RETAILER>? = sessionRetailerToken
            override val retailer: LayoutRetailer = LayoutRetailer(createdAtMillis = RETAILER_CREATED_AT_MILLIS)
        }.setRequestId("test-request") as UnimplementedLayoutCompilerContext
        if (platform != null) {
            context.setPlatform(platform)
        }
        return context
    }

    @Test
    fun `produces returns null when session has no retailer token`() {
        val context = compilerContext(sessionRetailerToken = null)

        assertThat(recommender.produces(context)).isNull()
    }

    @Test
    fun `produces returns null without fetching ideas when the retailer was created before the cutoff`() {
        every { retailerEligibilityResolver.isCreatedAtEligible(RETAILER_CREATED_AT_MILLIS) } returns false

        assertThat(recommender.produces(compilerContext())).isNull()
        verify(exactly = 0) { thematicIdeasSduiRecommendationService.getThematicIdeas(any(), any()) }
    }

    @Test
    fun `produces returns null when the retailer has no eligible ideas in dynamo`() {
        val context = compilerContext()
        every { thematicIdeasSduiRecommendationService.getThematicIdeas(retailerToken) } returns listOf()

        assertThat(recommender.produces(context)).isNull()
    }

    @Test
    fun `produces returns the real ideas in treatment`() {
        val context = compilerContext()
        val ideas = listOf(idea())
        every { thematicIdeasSduiRecommendationService.getThematicIdeas(retailerToken) } returns ideas
        every { settings.get(any<RetailerSessionData>(), THEMATIC_IDEAS_HUB_260819) } returns true
        every { thematicIdeasSduiRecommendationService.markShown(ideas) } returns Unit

        val updated = recommender.produces(context) as? ThematicIdeasSduiData

        assertThat(updated).isNotNull()
        verify { thematicIdeasSduiRecommendationService.markShown(ideas) }
        assertThat(updated!!.recommenderClassName).isEqualTo("ThematicIdeasSduiProducerRecommender")
        assertThat(updated.ideas).isEqualTo(ideas)
        assertThat(updated.type).isNull()
        assertThat(updated.onClickEventName).isEqualTo(THEMATIC_IDEAS_CAROUSEL)
        assertThat(updated.recoveryKeys).containsExactlyElementsOf(
            ideas.flatMap { it.productTokens }.map { ProductForEnrichment(token = it) },
        )
    }

    @Test
    fun `produces recovers each idea's first 5 products in idea order without duplicates`() {
        val first = idea(productTokens = List(8) { Token.generate<PRODUCT>() })
        val secondOnlyProduct = Token.generate<PRODUCT>()
        val second = idea(productTokens = listOf(first.productTokens[0], secondOnlyProduct))
        val ideas = listOf(first, second)
        every { thematicIdeasSduiRecommendationService.getThematicIdeas(retailerToken) } returns ideas
        every { settings.get(any<RetailerSessionData>(), THEMATIC_IDEAS_HUB_260819) } returns true
        every { thematicIdeasSduiRecommendationService.markShown(ideas) } returns Unit

        val updated = recommender.produces(compilerContext()) as? ThematicIdeasSduiData

        assertThat(updated!!.recoveryKeys).containsExactlyElementsOf(
            (first.productTokens.take(5) + secondOnlyProduct).map { ProductForEnrichment(token = it) },
        )
    }

    @Test
    fun `produces marks only the first ideas as shown in treatment`() {
        val ideas = List(5) { idea() }
        val firstIdeas = ideas.take(ThematicIdeaConstants.IDEAS_MARKED_SHOWN_PER_VIEW)
        every { thematicIdeasSduiRecommendationService.getThematicIdeas(retailerToken) } returns ideas
        every { settings.get(any<RetailerSessionData>(), THEMATIC_IDEAS_HUB_260819) } returns true
        every { thematicIdeasSduiRecommendationService.markShown(firstIdeas) } returns Unit

        val updated = recommender.produces(compilerContext()) as? ThematicIdeasSduiData

        verify(exactly = 1) { thematicIdeasSduiRecommendationService.markShown(firstIdeas) }
        assertThat(updated!!.ideas).isEqualTo(ideas)
    }

    @Test
    fun `produces does not mark ideas as shown when impersonating in treatment`() {
        val ideas = listOf(idea())
        every { thematicIdeasSduiRecommendationService.getThematicIdeas(retailerToken) } returns ideas
        every { settings.get(any<RetailerSessionData>(), THEMATIC_IDEAS_HUB_260819) } returns true

        val updated = recommender.produces(compilerContext(isImpersonating = true)) as? ThematicIdeasSduiData

        verify(exactly = 0) { thematicIdeasSduiRecommendationService.markShown(any()) }
        assertThat(updated!!.ideas).isEqualTo(ideas)
    }

    @Test
    fun `produces returns a no-op marker with no ideas in control`() {
        val context = compilerContext()
        val ideas = listOf(idea())
        every { thematicIdeasSduiRecommendationService.getThematicIdeas(retailerToken) } returns ideas
        every { settings.get(any<RetailerSessionData>(), THEMATIC_IDEAS_HUB_260819) } returns false

        val updated = recommender.produces(context) as? ThematicIdeasSduiData

        assertThat(updated).isNotNull()
        verify(exactly = 0) { thematicIdeasSduiRecommendationService.markShown(any()) }
        assertThat(updated!!.ideas).isEmpty()
        assertThat(updated.type).isEqualTo(ComponentType.NO_OP_LAYOUT_ELEMENT)
    }

    @Test
    fun `convert builds the carousel and assigns the xp setting on view in treatment`() {
        val context = compilerContext()
        val ideas = listOf(idea())
        val recoveryKeys = ideas.flatMap { it.productTokens }.map { ProductForEnrichment(token = it) }
        val data = ThematicIdeasSduiData(
            onClickEventName = THEMATIC_IDEAS_CAROUSEL,
            type = null,
            ideas = ideas,
            recoveryKeys = recoveryKeys,
        )
        val carouselComponent = Component()
        every {
            thematicIdeasSduiRecommendationService.buildThematicIdeasCarousel(
                context = context,
                ideas = ideas,
                productKeys = recoveryKeys,
                batch = any(),
                title = TITLE,
                componentName = THEMATIC_IDEAS_CAROUSEL,
                componentContainerData = null,
                componentContainerStyle = SDUIComponentContainerFactory.ComponentContainerStyleSpec(
                    horizontalSpacing = SDUIComponentContainerFactory.HorizontalSpacing.ResponsiveSpacing(
                        responsiveHorizontalSpacing = ResponsiveSpacing(tabletAndAbove = Spacing.XXL),
                    ),
                ),
                onView = listOf(Action(assignSetting = AssignSettingAction(settingName = THEMATIC_IDEAS_HUB_260819.name))),
            )
        } returns listOf(carouselComponent)

        val result = recommender.convert(context = context, data = data, batch = mockk<TileBatch>())

        assertThat(result).containsExactly(carouselComponent)
    }

    @Test
    fun `convert builds the carousel edge-to-edge on mobile app`() {
        val context = compilerContext(platform = LayoutElement.Platform.APP)
        val ideas = listOf(idea())
        val recoveryKeys = ideas.flatMap { it.productTokens }.map { ProductForEnrichment(token = it) }
        val data = ThematicIdeasSduiData(
            onClickEventName = THEMATIC_IDEAS_CAROUSEL,
            type = null,
            ideas = ideas,
            recoveryKeys = recoveryKeys,
        )
        val carouselComponent = Component()
        every {
            thematicIdeasSduiRecommendationService.buildThematicIdeasCarousel(
                context = context,
                ideas = ideas,
                productKeys = recoveryKeys,
                batch = any(),
                title = TITLE,
                componentName = THEMATIC_IDEAS_CAROUSEL,
                componentContainerData = null,
                componentContainerStyle = SDUIComponentContainerFactory.ComponentContainerStyleSpec(
                    horizontalSpacing = SDUIComponentContainerFactory.HorizontalSpacing.ResponsiveSpacing(
                        responsiveHorizontalSpacing = ResponsiveSpacing(tabletAndAbove = Spacing.SPACING_NONE),
                    ),
                ),
                onView = listOf(Action(assignSetting = AssignSettingAction(settingName = THEMATIC_IDEAS_HUB_260819.name))),
            )
        } returns listOf(carouselComponent)

        val result = recommender.convert(context = context, data = data, batch = mockk<TileBatch>())

        assertThat(result).containsExactly(carouselComponent)
    }

    @Test
    fun `convert builds an invisible assignment carrier and assigns the xp setting on view in control`() {
        val result = recommender.convert(
            context = compilerContext(),
            data = ThematicIdeasSduiData(
                onClickEventName = THEMATIC_IDEAS_CAROUSEL,
                type = ComponentType.NO_OP_LAYOUT_ELEMENT,
            ),
            batch = mockk<TileBatch>(),
        )

        val component = result.single()
        assertThat(component.loggingData?.componentName).isEqualTo(THEMATIC_IDEAS_CAROUSEL)
        assertThat(component.onView).containsExactly(
            Action(assignSetting = AssignSettingAction(settingName = THEMATIC_IDEAS_HUB_260819.name)),
        )
        assertThat(component.spacerComponent).isNotNull()
    }

    private fun idea(productTokens: List<Token<PRODUCT>> = listOf(Token.generate<PRODUCT>())): ThematicIdeaData =
        ThematicIdeaData(
            token = Token.generate<THEMATIC_IDEA>(),
            retailerToken = retailerToken,
            name = "Cozy Autumn Picks",
            description = "Warm up your shelves",
            productTokens = productTokens,
            rank = 1,
        )
}
