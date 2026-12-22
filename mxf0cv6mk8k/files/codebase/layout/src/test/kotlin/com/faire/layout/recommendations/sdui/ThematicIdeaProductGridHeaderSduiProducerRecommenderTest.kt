package com.faire.layout.recommendations.sdui

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.THEMATIC_IDEA
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.layout.OnClickEventNames.THEMATIC_IDEA_PAGE_PRODUCT_GRID_HEADER
import com.faire.layout.general_components.HeaderCommunityComponentResolver
import com.faire.layout.recommendations.sdui.ThematicIdeaProductGridHeaderSduiProducerRecommender.Companion.TAGLINE_STRING_KEY
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.TileBatch
import com.faire.localization.StringTranslator
import com.faire.proto.data.ColorTokenKey
import com.faire.proto.data.ContentWidth
import com.faire.proto.data.HeaderCommunityComponent
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.ResponsiveSpacing
import com.faire.proto.data.Spacing
import com.faire.proto.data.TextStyleType
import com.faire.proto.data.ThematicIdeaPageLayoutRequest
import com.faire.retailers.thematic_ideas.ThematicIdeaData
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import kotlin.reflect.jvm.jvmName

@TagProductArea(ProductArea.RECOMMENDATIONS_INFRASTRUCTURE)
internal class ThematicIdeaProductGridHeaderSduiProducerRecommenderTest {
    private val thematicIdeasSduiRecommendationService = mockk<ThematicIdeasSduiRecommendationService>()
    private val stringTranslator = mockk<StringTranslator>()

    private val retailerToken: Token<RETAILER> = "r_test".toToken()
    private val ideaToken: Token<THEMATIC_IDEA> = Token.generate()
    private val retailerSessionData = mockk<RetailerSessionData>()
    private val context = mockk<LayoutCompilerContext>()

    private val headerCommunityComponentResolver = mockk<HeaderCommunityComponentResolver>()

    private val recommender = ThematicIdeaProductGridHeaderSduiProducerRecommender(
        thematicIdeasSduiRecommendationService = thematicIdeasSduiRecommendationService,
        stringTranslator = stringTranslator,
        headerCommunityComponentResolver = headerCommunityComponentResolver,
    )

    @BeforeEach
    fun setUp() {
        every { context.retailerTokenOptional } returns retailerToken
        every { context.request } returns ThematicIdeaPageLayoutRequest(ideaToken = ideaToken.id)
        every { context.requestId } returns "test-request"
        every { context.platform } returns LayoutElement.Platform.WEB
        every { context.layoutCompiler } returns null
        every { context.sessionData } returns retailerSessionData
        every { headerCommunityComponentResolver.shouldUseHeaderCommunityComponent(retailerSessionData) } returns false
        every { stringTranslator.get(TAGLINE_STRING_KEY) } returns "Idea for you"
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
    fun `produces returns null when the idea does not exist`() {
        every { thematicIdeasSduiRecommendationService.getThematicIdea(retailerToken, ideaToken) } returns null

        assertThat(recommender.produces(context)).isNull()
    }

    @Test
    fun `produces returns null when the idea has no products`() {
        every {
            thematicIdeasSduiRecommendationService.getThematicIdea(retailerToken, ideaToken)
        } returns idea(productTokens = listOf())

        assertThat(recommender.produces(context)).isNull()
    }

    @Test
    fun `produces returns the idea's title, subtitle, and click event name`() {
        val theIdea = idea(productTokens = listOf(Token.generate<PRODUCT>()))
        every { thematicIdeasSduiRecommendationService.getThematicIdea(retailerToken, ideaToken) } returns theIdea

        val updated = recommender.produces(context) as? ThematicIdeaProductGridHeaderSduiData

        assertThat(updated).isNotNull()
        assertThat(updated!!.title).isEqualTo(theIdea.name)
        assertThat(updated.subtitle).isEqualTo(theIdea.description)
        assertThat(updated.onClickEventName).isEqualTo(THEMATIC_IDEA_PAGE_PRODUCT_GRID_HEADER)
    }

    @Test
    fun `convert returns a tagline-title-subtitle header`() {
        val data = data()

        val result = recommender.convert(context = context, data = data, batch = mockk<TileBatch>())

        assertThat(result).hasSize(1)
        val header = result.single().headerComponent
        assertThat(header?.taglineElement?.slateTextSegments?.single()?.content).isEqualTo("Idea for you")
        assertThat(header?.taglineElement?.slateTextSegments?.single()?.type).isEqualTo(TextStyleType.LABEL)
        assertThat(header?.taglineElement?.slateTextSegments?.single()?.color)
            .isEqualTo(ColorTokenKey.CORE_TEXT_SECONDARY)
        assertThat(header?.titleElement?.slateTextSegments?.single()?.content).isEqualTo(data.title)
        assertThat(header?.titleElement?.slateTextSegments?.single()?.type).isEqualTo(TextStyleType.DISPLAY_S_SERIF)
        assertThat(header?.subTitleElement?.slateTextSegments?.single()?.content).isEqualTo(data.subtitle)
        assertThat(header?.subTitleElement?.slateTextSegments?.single()?.type).isEqualTo(TextStyleType.PARAGRAPH)

        val style = result.single().style!!
        assertThat(style.responsiveTopSpacing).isEqualTo(ResponsiveSpacing(mobileAndAbove = Spacing.XL))
        assertThat(style.responsiveBottomSpacing).isEqualTo(ResponsiveSpacing(mobileAndAbove = Spacing.L))
        assertThat(style.responsiveHorizontalSpacing).isEqualTo(
            ResponsiveSpacing(
                mobileAndAbove = Spacing.R,
                tabletAndAbove = Spacing.XXL,
                desktopAndAbove = Spacing.XXL,
            ),
        )
        assertThat(style.contentWidth).isEqualTo(ContentWidth.DESKTOP_XLARGE)
    }

    @Test
    fun `convert returns a community tagline-title-subtitle header when header community component is enabled`() {
        every { headerCommunityComponentResolver.shouldUseHeaderCommunityComponent(retailerSessionData) } returns true
        val data = data()

        val result = recommender.convert(context = context, data = data, batch = mockk<TileBatch>())

        val component = result.single()
        assertThat(component.headerComponent).isNull()
        with(component.headerCommunityComponent!!.text!!) {
            assertThat(tagline).isEqualTo("Idea for you")
            assertThat(title!!.slateTextSegments.single().content).isEqualTo(data.title)
            assertThat(title!!.slateTextSegments.single().type).isEqualTo(TextStyleType.DISPLAY_S_SERIF)
            assertThat(subtitle).isEqualTo(data.subtitle)
        }
        with(component.loggingData!!) {
            assertThat(componentType).isEqualTo(HeaderCommunityComponent::class.jvmName)
            assertThat(componentName).isEqualTo(THEMATIC_IDEA_PAGE_PRODUCT_GRID_HEADER)
        }
        assertThat(component.isRequiredForInteractivity).isFalse()

        val style = component.style!!
        assertThat(style.responsiveTopSpacing).isEqualTo(ResponsiveSpacing(mobileAndAbove = Spacing.XL))
        assertThat(style.responsiveBottomSpacing).isEqualTo(ResponsiveSpacing(mobileAndAbove = Spacing.L))
        assertThat(style.responsiveHorizontalSpacing).isEqualTo(
            ResponsiveSpacing(
                mobileAndAbove = Spacing.R,
                tabletAndAbove = Spacing.XXL,
                desktopAndAbove = Spacing.XXL,
            ),
        )
        assertThat(style.contentWidth).isEqualTo(ContentWidth.DESKTOP_XLARGE)
    }

    @Test
    fun `convert uses section header title type and L bottom spacing on mobile app`() {
        every { context.platform } returns LayoutElement.Platform.APP
        val data = data()

        val result = recommender.convert(context = context, data = data, batch = mockk<TileBatch>())

        val component = result.single()
        assertThat(component.headerComponent?.titleElement?.slateTextSegments?.single()?.type)
            .isEqualTo(TextStyleType.SECTION_HEADER)
        with(component.style!!) {
            assertThat(responsiveTopSpacing).isEqualTo(ResponsiveSpacing(mobileAndAbove = Spacing.XS))
            assertThat(responsiveBottomSpacing).isEqualTo(ResponsiveSpacing(mobileAndAbove = Spacing.L))
        }
    }

    @Test
    fun `convert uses section header title type on the community header on mobile app`() {
        every { context.platform } returns LayoutElement.Platform.APP
        every { headerCommunityComponentResolver.shouldUseHeaderCommunityComponent(retailerSessionData) } returns true
        val data = data()

        val result = recommender.convert(context = context, data = data, batch = mockk<TileBatch>())

        val component = result.single()
        assertThat(component.headerCommunityComponent?.text?.title?.slateTextSegments?.single()?.type)
            .isEqualTo(TextStyleType.SECTION_HEADER)
        with(component.style!!) {
            assertThat(responsiveTopSpacing).isEqualTo(ResponsiveSpacing(mobileAndAbove = Spacing.XS))
            assertThat(responsiveBottomSpacing).isEqualTo(ResponsiveSpacing(mobileAndAbove = Spacing.L))
        }
    }

    private fun idea(productTokens: List<Token<PRODUCT>>): ThematicIdeaData = ThematicIdeaData(
        token = ideaToken,
        retailerToken = retailerToken,
        name = "Cozy Autumn Picks",
        description = "Warm up your shelves",
        productTokens = productTokens,
        rank = 1,
    )

    private fun data(): ThematicIdeaProductGridHeaderSduiData = ThematicIdeaProductGridHeaderSduiData(
        onClickEventName = THEMATIC_IDEA_PAGE_PRODUCT_GRID_HEADER,
        title = "Cozy Autumn Picks",
        subtitle = "Warm up your shelves",
    )
}
