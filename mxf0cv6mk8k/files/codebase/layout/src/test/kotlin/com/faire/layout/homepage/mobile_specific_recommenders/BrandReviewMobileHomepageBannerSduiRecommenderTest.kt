package com.faire.layout.homepage.mobile_specific_recommenders

import com.faire.brand.reviews.reviewForBrandOrderWithRating
import com.faire.common.Token
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.TokenType.RETAILER
import com.faire.common.UrlFactory
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.layout.CoreLayoutSetting.DUAL_WRITE_SDUI_TEXT_SIBLINGS_261106
import com.faire.layout.LayoutServiceSetting.MIGRATE_BRAND_REVIEW_MOBILE_HOMEPAGE_BANNER_RECOMMENDER_260627
import com.faire.layout.OnClickEventNames
import com.faire.layout.UnimplementedLayoutCompilerContext
import com.faire.layout.components.BrandReviewBannerComponentFactory
import com.faire.layout.homepage.BrandReviewMobileHomepageBannerRecommendation
import com.faire.layout.homepage.BrandReviewMobileHomepageBannerRecommendationService
import com.faire.layout.translator.LayoutElementTranslator
import com.faire.layout_compiler.ComponentType
import com.faire.layout_compiler.TileBatch
import com.faire.layout_compiler.layout_calculator.LayoutCalculatorContext
import com.faire.proto.data.Action
import com.faire.proto.data.BrandReviewBannerComponent
import com.faire.proto.data.ColorTokenKey
import com.faire.proto.data.Component
import com.faire.proto.data.ComponentLoggingData
import com.faire.proto.data.DismissAction
import com.faire.proto.data.FaireIcon
import com.faire.proto.data.Image
import com.faire.proto.data.ImageElement
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.NavigateAction
import com.faire.proto.data.Opacity
import com.faire.proto.data.OverlayElement
import com.faire.proto.data.Radius
import com.faire.proto.data.RecordMilestoneAction
import com.faire.proto.data.ServerColor
import com.faire.proto.data.Spacing
import com.faire.proto.data.TextElement
import com.faire.proto.data.TextStyleType
import com.faire.proto.data.UserMilestone
import com.faire.proto.data.UserMilestone.RetailerMilestone.BRAND_REVIEW_SUGGESTION_MOBILE_BANNER_SEEN
import com.faire.proto.data.WebClientSize
import com.faire.proto.layout.LayoutRetailer
import com.faire.proto.slate.foundations.Color
import com.faire.retailers.pre_signup_activities.RetailerPreSignUpActivity
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test
import kotlin.reflect.jvm.jvmName

@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
internal class BrandReviewMobileHomepageBannerSduiRecommenderTest {
    private val recommendationService = mockk<BrandReviewMobileHomepageBannerRecommendationService>()
    private val brandReviewBannerComponentFactory = mockk<BrandReviewBannerComponentFactory>()
    private val layoutElementTranslator = mockk<LayoutElementTranslator>()
    private val settings = mockk<Settings>()

    private val recommender = BrandReviewMobileHomepageBannerSduiRecommender(
        recommendationService = recommendationService,
        brandReviewBannerComponentFactory = brandReviewBannerComponentFactory,
        layoutElementTranslator = layoutElementTranslator,
        settings = settings,
    )

    private val retailerToken = Token.generate<RETAILER>()

    @Test
    fun `generate returns updated data when service resolves a recommendation`() {
        val recommendation = sampleRecommendation()
        every { recommendationService.resolveRecommendation(retailerToken) } returns recommendation

        val result = recommender.generate(calculatorContext(), retailerToken.id)

        assertThat(result).hasSize(1)
        assertThat(result!!.single().recommenderClassName).isEqualTo("BrandReviewMobileHomepageBannerSduiRecommender")
        assertThat(result.single().brandOrderToken).isEqualTo(recommendation.brandOrderToken.id)
    }

    @Test
    fun `update returns null when migration setting is off`() {
        every { settings.get(any<RetailerSessionData>(), MIGRATE_BRAND_REVIEW_MOBILE_HOMEPAGE_BANNER_RECOMMENDER_260627) } returns false

        val result = recommender.update(compilerContext(retailerSession(), LayoutElement.Platform.APP), sampleUpdatedData())

        assertThat(result).isNull()
    }

    @Test
    fun `update returns data for the app`() {
        val data = sampleUpdatedData()
        val context = compilerContext(retailerSession(), LayoutElement.Platform.APP)
        every { settings.get(any<RetailerSessionData>(), MIGRATE_BRAND_REVIEW_MOBILE_HOMEPAGE_BANNER_RECOMMENDER_260627) } returns true
        every { recommendationService.validateAndPrepareForRequest(context, any<BrandReviewMobileHomepageBannerRecommendation>()) } answers {
            secondArg()
        }

        val result = recommender.update(context, data)

        assertThat(result).isEqualTo(data)
    }

    @Test
    fun `update returns null on web without validating the recommendation`() {
        every { settings.get(any<RetailerSessionData>(), MIGRATE_BRAND_REVIEW_MOBILE_HOMEPAGE_BANNER_RECOMMENDER_260627) } returns true

        val result = recommender.update(compilerContext(retailerSession(), LayoutElement.Platform.WEB), sampleUpdatedData())

        assertThat(result).isNull()
        verify(exactly = 0) { recommendationService.validateAndPrepareForRequest(any(), any<BrandReviewMobileHomepageBannerRecommendation>()) }
    }

    @Test
    fun `update returns null when the platform is unknown`() {
        every { settings.get(any<RetailerSessionData>(), MIGRATE_BRAND_REVIEW_MOBILE_HOMEPAGE_BANNER_RECOMMENDER_260627) } returns true

        val result = recommender.update(compilerContext(retailerSession(), platform = null), sampleUpdatedData())

        assertThat(result).isNull()
        verify(exactly = 0) { recommendationService.validateAndPrepareForRequest(any(), any<BrandReviewMobileHomepageBannerRecommendation>()) }
    }

    @Test
    fun `convert builds banner component via provider`() {
        val data = sampleUpdatedData()
        every { layoutElementTranslator.get("layout.homepage_brand_review_request.title", data.brandName) } returns "Title"
        every {
            brandReviewBannerComponentFactory.buildComponent(
                title = "Title",
                productImages = data.productImages,
                ctaLink = data.ctaLink,
                onClickEventName = data.onClickEventName!!,
                requestId = "request-id",
                loggingData = data.loggingData,
                milestone = data.milestone,
            )
        } returns Component(loggingData = data.loggingData)

        val components = recommender.convert(compilerContext(retailerSession()), data, TileBatch.EMPTY)

        assertThat(components).hasSize(1)
    }

    @Test
    fun `convert produces fully configured banner Component`() {
        val urlFactory = mockk<UrlFactory>()
        val urlFactoryBuilderProvider = mockk<UrlFactory.Builder.Provider> {
            every { get() } returns mockk {
                every { build(viewOnTheWeb = true) } returns urlFactory
            }
        }
        every { settings.get(DUAL_WRITE_SDUI_TEXT_SIBLINGS_261106) } returns false
        val realFactory = BrandReviewBannerComponentFactory(
            urlFactoryBuilder = urlFactoryBuilderProvider,
            settings = settings,
        )
        val recommenderWithRealFactory = BrandReviewMobileHomepageBannerSduiRecommender(
            recommendationService = recommendationService,
            brandReviewBannerComponentFactory = realFactory,
            layoutElementTranslator = layoutElementTranslator,
            settings = settings,
        )
        val data = sampleUpdatedData()
        every { layoutElementTranslator.get("layout.homepage_brand_review_request.title", data.brandName) } returns "How was your order with Brand?"

        val components = recommenderWithRealFactory.convert(compilerContext(retailerSession()), data, TileBatch.EMPTY)

        assertThat(components).hasSize(1)
        val component = components.single()
        assertThat(component).isEqualTo(
            Component(
                id = component.id,
                viewports = listOf(WebClientSize.MOBILE),
                style = Component.ComponentStyle(horizontalSpacing = Spacing.R),
                isRequiredForInteractivity = false,
                loadingState = Component.LoadingState.LOADED,
                loggingData = ComponentLoggingData(
                    componentType = BrandReviewBannerComponent::class.jvmName,
                    componentName = OnClickEventNames.BRAND_REVIEW_REQUESTS,
                    requestId = "request-id",
                ),
                onView = listOf(
                    Action(
                        recordMilestone = RecordMilestoneAction(
                            milestone = BRAND_REVIEW_SUGGESTION_MOBILE_BANNER_SEEN,
                            milestoneName = BRAND_REVIEW_SUGGESTION_MOBILE_BANNER_SEEN.name,
                        ),
                    ),
                ),
                brandReviewBannerComponent = BrandReviewBannerComponent(
                    title = TextElement(
                        text = "How was your order with Brand?",
                        style = TextElement.TextElementStyle(
                            type = TextStyleType.SUBHEADING,
                            color = ColorTokenKey.CORE_TEXT_PRIMARY,
                            decorator = TextElement.TextDecorator.EMPHASIS,
                        ),
                    ),
                    images = listOf(
                        ImageElement(
                            image = data.productImages.single(),
                            onClick = listOf(
                                Action(navigate = NavigateAction(link = data.ctaLink)),
                                Action(dismiss = DismissAction()),
                            ),
                            cornerRadius = Radius.RADIUS_S,
                            overlay = OverlayElement(
                                color = ColorTokenKey.CORE_SURFACE_ENABLED,
                                opacity = Opacity.OPACITY_5,
                            ),
                        ),
                    ),
                    reviewLinks = (1..5).map { rating ->
                        BrandReviewBannerComponent.ReviewLinkComponent(
                            rating = rating,
                            onClick = listOf(
                                Action(
                                    navigate = NavigateAction(
                                        link = urlFactory.reviewForBrandOrderWithRating(data.ctaLink, rating).toString(),
                                    ),
                                ),
                                Action(dismiss = DismissAction()),
                            ),
                            icon = FaireIcon(type = FaireIcon.Type.STAR),
                            iconSize = 40,
                        )
                    },
                    onClick = listOf(
                        Action(navigate = NavigateAction(link = data.ctaLink)),
                        Action(dismiss = DismissAction()),
                    ),
                    style = BrandReviewBannerComponent.BrandReviewBannerStyle(
                        backgroundColor = ColorTokenKey.CORE_BACKGROUND_PRIMARY,
                        cornerRadius = Radius.RADIUS_M,
                        backgroundServerColor = ServerColor(slateColor = Color.SURFACE_PRIMARY),
                    ),
                ),
            ),
        )
        assertThat(component.id).isNotBlank()
    }

    private fun sampleRecommendation(): BrandReviewMobileHomepageBannerRecommendation {
        return BrandReviewMobileHomepageBannerRecommendation(
            brandOrderToken = Token.generate<BRAND_ORDER>(),
            deliveredAt = DateTime.parse("2026-01-01T00:00:00Z"),
            brandName = "Brand",
            productImages = listOf(Image(url = "https://example.com/image.jpg")),
            ctaLink = "https://example.com/review",
            onClickEventName = OnClickEventNames.BRAND_REVIEW_REQUESTS,
            loggingData = ComponentLoggingData(componentName = OnClickEventNames.BRAND_REVIEW_REQUESTS),
            milestone = UserMilestone(retailerMilestone = BRAND_REVIEW_SUGGESTION_MOBILE_BANNER_SEEN),
        )
    }

    private fun sampleUpdatedData(): BrandReviewMobileHomepageBannerUpdatedData {
        val recommendation = sampleRecommendation()
        return BrandReviewMobileHomepageBannerUpdatedData(
            recommenderClassName = "BrandReviewMobileHomepageBannerSduiRecommender",
            identifier = retailerToken.id,
            onClickEventName = recommendation.onClickEventName,
            type = ComponentType.BRAND_REVIEW_BANNER,
            brandOrderToken = recommendation.brandOrderToken.id,
            deliveredAtMillis = recommendation.deliveredAt.millis,
            brandName = recommendation.brandName,
            productImages = recommendation.productImages,
            ctaLink = recommendation.ctaLink,
            loggingData = recommendation.loggingData,
            milestone = recommendation.milestone,
        )
    }

    private fun retailerSession(): RetailerSessionData {
        val session = mockk<RetailerSessionData>(relaxed = true)
        every { session.retailerToken } returns retailerToken
        return session
    }

    private fun calculatorContext(): LayoutCalculatorContext = SduiTestLayoutCalculatorContext(
        retailerToken = retailerToken,
        displayPage = LayoutElement.DisplayPage.HOMEPAGE,
    )

    private fun compilerContext(
        session: SessionData,
        platform: LayoutElement.Platform? = LayoutElement.Platform.APP,
    ): UnimplementedLayoutCompilerContext {
        return object : UnimplementedLayoutCompilerContext() {
            override val sessionData: SessionData = session
        }.apply {
            setRequestId("request-id")
            platform?.let { setPlatform(it) }
        }
    }
}

private class SduiTestLayoutCalculatorContext(
    retailerToken: Token<RETAILER>,
    displayPage: LayoutElement.DisplayPage,
) : LayoutCalculatorContext() {
    override val retailer: LayoutRetailer = LayoutRetailer()
    override val isApparelRetailer: Boolean = false
    override val daysFromRetailerSignUp: Int = 0
    override val retailerPreSignUpActivity: RetailerPreSignUpActivity? = null

    init {
        setRetailerToken(retailerToken)
        setDisplayPage(displayPage)
    }
}
