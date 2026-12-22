package com.faire.layout.home_feed

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.THEMATIC_IDEA
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.FakeRetailerSessionData
import com.faire.core.session.SessionData
import com.faire.layout.OnClickEventNames.HOME_FEED
import com.faire.layout.UnimplementedLayoutCompilerContext
import com.faire.layout.general_components.HeaderCommunityComponentResolver
import com.faire.layout.recommendations.sdui.ThematicIdeasSduiRecommendationService
import com.faire.layout.thematic_ideas.ThematicIdeasRetailerEligibilityResolver
import com.faire.layout_compiler.TileBatch
import com.faire.localization.StringTranslator
import com.faire.product_tiles.ProductTileSetting.MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103
import com.faire.proto.data.ColorTokenKey
import com.faire.proto.data.ComponentContainerDefinition
import com.faire.proto.data.HomeFeedLayoutRequest
import com.faire.proto.data.Spacing
import com.faire.proto.data.TextStyleType
import com.faire.proto.layout.LayoutRetailer
import com.faire.proto.logging.ProductContainerDefinition
import com.faire.proto.logging.ProductContainerVariant.PRODUCT_CONTAINER_VARIANT_EMPTY
import com.faire.proto.logging.ProductSurfaceContainer
import com.faire.retailers.thematic_ideas.ThematicIdeaData
import com.faire.search.thematic_ideas.ThematicIdeasSetting.THEMATIC_IDEAS_HUB_260819
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val REQUEST_ID = "test-request-id"
private const val RETAILER_CREATED_AT_MILLIS = 1_000L

@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
internal class HomeFeedTitleProducerRecommenderTest {
    private val retailerSessionData = FakeRetailerSessionData(retailerToken = Token.generate<RETAILER>())

    private val stringTranslator = mockk<StringTranslator>()
    private val settings = mockk<Settings>()
    private val thematicIdeasSduiRecommendationService = mockk<ThematicIdeasSduiRecommendationService>()

    private val headerCommunityComponentResolver = mockk<HeaderCommunityComponentResolver>()
    private val thematicIdeasRetailerEligibilityResolver = mockk<ThematicIdeasRetailerEligibilityResolver>()

    private val recommender = HomeFeedTitleProducerRecommender(
        stringTranslator = stringTranslator,
        settings = settings,
        thematicIdeasSduiRecommendationService = thematicIdeasSduiRecommendationService,
        headerCommunityComponentResolver = headerCommunityComponentResolver,
        thematicIdeasRetailerEligibilityResolver = thematicIdeasRetailerEligibilityResolver,
    )

    @BeforeEach
    fun setUp() {
        every { stringTranslator.get(any<String>()) } answers { firstArg() }
        every { settings.get(retailerSessionData, MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103) } returns false
        every { settings.get(retailerSessionData, THEMATIC_IDEAS_HUB_260819) } returns false
        every { headerCommunityComponentResolver.shouldUseHeaderCommunityComponent(retailerSessionData) } returns false
        every { thematicIdeasSduiRecommendationService.getThematicIdeas(retailerSessionData.retailerToken) } returns listOf()
        every { thematicIdeasRetailerEligibilityResolver.isCreatedAtEligible(RETAILER_CREATED_AT_MILLIS) } returns true
    }

    @Test
    fun `produces emits the header data on the first batch only`() {
        assertThat(recommender.produces(createContext(pageNumber = 1))).isNotNull()
        assertThat(recommender.produces(createContext(pageNumber = 2))).isNull()
    }

    @Test
    fun `produces returns null when the request is not a HomeFeedLayoutRequest`() {
        val context = createContext(pageNumber = 1).setRequest(null)

        assertThat(recommender.produces(context)).isNull()
    }

    @Test
    fun `convert builds the feed header component`() {
        val context = createContext(pageNumber = 1)

        val component = recommender.convert(context, HomeFeedTitleData(), TileBatch.EMPTY).single()

        with(component.loggingData!!) {
            assertThat(componentName).isEqualTo(HOME_FEED)
            assertThat(requestId).isEqualTo(REQUEST_ID)
            assertThat(componentType).isEqualTo("HEADER_COMPONENT")
            assertThat(componentContainerDefinition)
                .isEqualTo(
                    ComponentContainerDefinition(
                        productContainerDefinition = ProductContainerDefinition(
                            productSurfaceContainer = ProductSurfaceContainer.HOME_FEED,
                            productContainerVariant = PRODUCT_CONTAINER_VARIANT_EMPTY,
                        ),
                    ),
                )
        }
        with(component.headerComponent!!) {
            assertThat(title!!.text).isEqualTo("layout.homepage_home_feed.main_text")
            assertThat(title!!.style!!.type).isEqualTo(TextStyleType.PAGE_HEADER)
            assertThat(title!!.style!!.color).isEqualTo(ColorTokenKey.CORE_TEXT_PRIMARY)
            assertThat(titleElement).isNotNull()
        }
        assertThat(component.isRequiredForInteractivity).isNull()
        assertThat(component.style!!.horizontalSpacing).isNull()
        assertThat(component.style!!.responsiveTopSpacing!!.mobileAndAbove).isEqualTo(Spacing.S)
        assertThat(component.style!!.responsiveTopSpacing!!.tabletAndAbove).isEqualTo(Spacing.R)
        assertThat(component.style!!.responsiveBottomSpacing!!.mobileAndAbove).isEqualTo(Spacing.S)
    }

    @Test
    fun `convert builds the community feed header component when header community component is enabled`() {
        every { headerCommunityComponentResolver.shouldUseHeaderCommunityComponent(retailerSessionData) } returns true
        val context = createContext(pageNumber = 1)

        val component = recommender.convert(context, HomeFeedTitleData(), TileBatch.EMPTY).single()

        with(component.loggingData!!) {
            assertThat(componentName).isEqualTo(HOME_FEED)
            assertThat(requestId).isEqualTo(REQUEST_ID)
            assertThat(componentType).isEqualTo("HEADER_COMPONENT")
            assertThat(componentContainerDefinition)
                .isEqualTo(
                    ComponentContainerDefinition(
                        productContainerDefinition = ProductContainerDefinition(
                            productSurfaceContainer = ProductSurfaceContainer.HOME_FEED,
                            productContainerVariant = PRODUCT_CONTAINER_VARIANT_EMPTY,
                        ),
                    ),
                )
        }
        assertThat(component.headerComponent).isNull()
        with(component.headerCommunityComponent!!.text!!.title!!.slateTextSegments.single()) {
            assertThat(content).isEqualTo("layout.homepage_home_feed.main_text")
            assertThat(type).isEqualTo(TextStyleType.PAGE_HEADER)
            assertThat(color).isEqualTo(ColorTokenKey.CORE_TEXT_PRIMARY)
        }
        assertThat(component.isRequiredForInteractivity).isNull()
        assertThat(component.style!!.horizontalSpacing).isNull()
        assertThat(component.style!!.responsiveTopSpacing!!.mobileAndAbove).isEqualTo(Spacing.S)
        assertThat(component.style!!.responsiveTopSpacing!!.tabletAndAbove).isEqualTo(Spacing.R)
        assertThat(component.style!!.responsiveBottomSpacing!!.mobileAndAbove).isEqualTo(Spacing.S)
    }

    @Test
    fun `convert uses the discover more title when the retailer has eligible thematic ideas and is in the treatment`() {
        every {
            thematicIdeasSduiRecommendationService.getThematicIdeas(retailerSessionData.retailerToken)
        } returns listOf(thematicIdea())
        every { settings.get(retailerSessionData, THEMATIC_IDEAS_HUB_260819) } returns true
        val context = createContext(pageNumber = 1)

        val component = recommender.convert(context, HomeFeedTitleData(), TileBatch.EMPTY).single()

        assertThat(component.headerComponent!!.title!!.text)
            .isEqualTo("layout.homepage_home_feed.main_text_discover_more")
    }

    @Test
    fun `convert keeps the ideas for you title when eligible but not in the thematic ideas hub treatment`() {
        every {
            thematicIdeasSduiRecommendationService.getThematicIdeas(retailerSessionData.retailerToken)
        } returns listOf(thematicIdea())
        every { settings.get(retailerSessionData, THEMATIC_IDEAS_HUB_260819) } returns false
        val context = createContext(pageNumber = 1)

        val component = recommender.convert(context, HomeFeedTitleData(), TileBatch.EMPTY).single()

        assertThat(component.headerComponent!!.title!!.text).isEqualTo("layout.homepage_home_feed.main_text")
    }

    @Test
    fun `convert keeps the ideas for you title when the retailer was created before the thematic ideas cutoff`() {
        every {
            thematicIdeasSduiRecommendationService.getThematicIdeas(retailerSessionData.retailerToken)
        } returns listOf(thematicIdea())
        every { settings.get(retailerSessionData, THEMATIC_IDEAS_HUB_260819) } returns true
        every { thematicIdeasRetailerEligibilityResolver.isCreatedAtEligible(RETAILER_CREATED_AT_MILLIS) } returns false
        val context = createContext(pageNumber = 1)

        val component = recommender.convert(context, HomeFeedTitleData(), TileBatch.EMPTY).single()

        assertThat(component.headerComponent!!.title!!.text).isEqualTo("layout.homepage_home_feed.main_text")
    }

    @Test
    fun `convert keeps the ideas for you title when in the treatment but not eligible`() {
        every { settings.get(retailerSessionData, THEMATIC_IDEAS_HUB_260819) } returns true
        val context = createContext(pageNumber = 1)

        val component = recommender.convert(context, HomeFeedTitleData(), TileBatch.EMPTY).single()

        assertThat(component.headerComponent!!.title!!.text).isEqualTo("layout.homepage_home_feed.main_text")
    }

    @Test
    fun `convert applies horizontal spacing under grid immersion`() {
        every { settings.get(retailerSessionData, MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103) } returns true
        val context = createContext(pageNumber = 1)

        val component = recommender.convert(context, HomeFeedTitleData(), TileBatch.EMPTY).single()

        assertThat(component.style!!.horizontalSpacing).isEqualTo(Spacing.R)
    }

    private fun thematicIdea(): ThematicIdeaData = ThematicIdeaData(
        token = Token.generate<THEMATIC_IDEA>(),
        retailerToken = retailerSessionData.retailerToken,
        name = "Cozy Autumn Picks",
        description = "Warm up your shelves",
        productTokens = listOf(Token.generate<PRODUCT>()),
        rank = 1,
    )

    private fun createContext(pageNumber: Int): TestHomeFeedCompilerContext {
        val context = TestHomeFeedCompilerContext(sessionDataArg = retailerSessionData)
        context
            .setRequest(HomeFeedLayoutRequest())
            .setRequestId(REQUEST_ID)
            .setPageNumber(pageNumber)
            .setPageSize(30)
        return context
    }

    private class TestHomeFeedCompilerContext(
        private val sessionDataArg: SessionData,
    ) : UnimplementedLayoutCompilerContext() {
        override val sessionData: SessionData
            get() = sessionDataArg
        override val retailer: LayoutRetailer = LayoutRetailer(createdAtMillis = RETAILER_CREATED_AT_MILLIS)
    }
}
