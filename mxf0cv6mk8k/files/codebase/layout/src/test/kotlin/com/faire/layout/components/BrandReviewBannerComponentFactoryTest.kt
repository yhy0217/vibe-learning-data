package com.faire.layout.components

import com.faire.brand.reviews.reviewForBrandOrderWithRating
import com.faire.common.UrlFactory
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.CoreLayoutSetting.DUAL_WRITE_SDUI_TEXT_SIBLINGS_261106
import com.faire.layout.OnClickEventNames
import com.faire.layout.server_driven_ui_converters.utils.SDUITextFactory
import com.faire.proto.data.Action
import com.faire.proto.data.BrandReviewBannerComponent
import com.faire.proto.data.ColorTokenKey
import com.faire.proto.data.Component
import com.faire.proto.data.ComponentLoggingData
import com.faire.proto.data.DismissAction
import com.faire.proto.data.FaireIcon
import com.faire.proto.data.Image
import com.faire.proto.data.ImageElement
import com.faire.proto.data.NavigateAction
import com.faire.proto.data.Opacity
import com.faire.proto.data.OverlayElement
import com.faire.proto.data.Radius
import com.faire.proto.data.RecordMilestoneAction
import com.faire.proto.data.ResponsiveSDUIText
import com.faire.proto.data.ServerColor
import com.faire.proto.data.Spacing
import com.faire.proto.data.TextElement
import com.faire.proto.data.TextStyleType
import com.faire.proto.data.UserMilestone
import com.faire.proto.data.UserMilestone.RetailerMilestone.BRAND_REVIEW_SUGGESTION_MOBILE_BANNER_SEEN
import com.faire.proto.data.WebClientSize
import com.faire.proto.slate.foundations.Color
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import kotlin.reflect.jvm.jvmName

private const val TITLE = "How was your order with Test Brand?"

@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
internal class BrandReviewBannerComponentFactoryTest {
    private val urlFactory = mockk<UrlFactory>()
    private val urlFactoryBuilder = mockk<UrlFactory.Builder> {
        every { build(viewOnTheWeb = true) } returns urlFactory
    }
    private val urlFactoryBuilderProvider = mockk<UrlFactory.Builder.Provider> {
        every { get() } returns urlFactoryBuilder
    }

    private val settings = mockk<Settings> {
        every { get(DUAL_WRITE_SDUI_TEXT_SIBLINGS_261106) } returns false
    }

    private val factory = BrandReviewBannerComponentFactory(
        urlFactoryBuilder = urlFactoryBuilderProvider,
        settings = settings,
    )

    private val ctaLink = "https://www.faire.com/brand-order/bo_test"
    private val productImage = Image(
        url = "https://cdn.faire.com/products/test.jpg",
        altText = "Product image",
        width = 48,
        height = 48,
        type = Image.Type.PRODUCT,
    )
    private val milestone = UserMilestone(retailerMilestone = BRAND_REVIEW_SUGGESTION_MOBILE_BANNER_SEEN)

    @Test
    fun `buildComponent produces correctly configured banner component`() {
        val component = factory.buildComponent(
            title = TITLE,
            productImages = listOf(productImage),
            ctaLink = ctaLink,
            onClickEventName = OnClickEventNames.BRAND_REVIEW_REQUESTS,
            requestId = "request-id",
            loggingData = ComponentLoggingData(componentInstanceIdentifier = "instance-1"),
            milestone = milestone,
        )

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
                    componentInstanceIdentifier = "instance-1",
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
                        text = TITLE,
                        style = TextElement.TextElementStyle(
                            type = TextStyleType.SUBHEADING,
                            color = ColorTokenKey.CORE_TEXT_PRIMARY,
                            decorator = TextElement.TextDecorator.EMPHASIS,
                        ),
                    ),
                    images = listOf(
                        ImageElement(
                            image = productImage,
                            onClick = componentLevelOnClickActions(),
                            cornerRadius = Radius.RADIUS_S,
                            overlay = OverlayElement(
                                color = ColorTokenKey.CORE_SURFACE_ENABLED,
                                opacity = Opacity.OPACITY_5,
                            ),
                        ),
                    ),
                    reviewLinks = expectedReviewLinks(),
                    onClick = componentLevelOnClickActions(),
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

    @Test
    fun `buildComponent also sends the title as ResponsiveSDUIText when sibling dual-write is enabled`() {
        every { settings.get(DUAL_WRITE_SDUI_TEXT_SIBLINGS_261106) } returns true

        val component = factory.buildComponent(
            title = TITLE,
            productImages = listOf(productImage),
            ctaLink = ctaLink,
            onClickEventName = OnClickEventNames.BRAND_REVIEW_REQUESTS,
            requestId = "request-id",
            loggingData = null,
            milestone = milestone,
        )

        with(component.brandReviewBannerComponent!!) {
            val legacyTitle = title!!
            assertThat(legacyTitle.text).isEqualTo(TITLE)
            assertThat(titleText)
                .isEqualTo(ResponsiveSDUIText(mobileAndAbove = SDUITextFactory.convertTextElementToSDUIText(legacyTitle)))
            assertThat(titleText!!.mobileAndAbove!!.slateTextSegments.single().content).isEqualTo(TITLE)
        }
    }

    private fun componentLevelOnClickActions(): List<Action> {
        return listOf(
            Action(navigate = NavigateAction(link = ctaLink)),
            Action(dismiss = DismissAction()),
        )
    }

    private fun expectedReviewLinks(): List<BrandReviewBannerComponent.ReviewLinkComponent> {
        return (1..5).map { rating ->
            BrandReviewBannerComponent.ReviewLinkComponent(
                rating = rating,
                onClick = listOf(
                    Action(
                        navigate = NavigateAction(
                            link = urlFactory.reviewForBrandOrderWithRating(ctaLink, rating).toString(),
                        ),
                    ),
                    Action(dismiss = DismissAction()),
                ),
                icon = FaireIcon(type = FaireIcon.Type.STAR),
                iconSize = 40,
            )
        }
    }
}
