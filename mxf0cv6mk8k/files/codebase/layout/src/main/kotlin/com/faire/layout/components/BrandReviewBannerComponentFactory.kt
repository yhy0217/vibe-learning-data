package com.faire.layout.components

import com.faire.brand.reviews.reviewForBrandOrderWithRating
import com.faire.common.UrlFactory
import com.faire.layout.CoreLayoutSetting.DUAL_WRITE_SDUI_TEXT_SIBLINGS_261106
import com.faire.layout.server_driven_ui_converters.utils.SDUIComponentContainerFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUITextFactory
import com.faire.layout.server_driven_ui_converters.utils.withBackgroundColor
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
import com.faire.proto.data.TextDecorator
import com.faire.proto.data.TextElement
import com.faire.proto.data.TextStyleType
import com.faire.proto.data.UserMilestone
import com.faire.proto.data.WebClientSize
import com.faire.proto.slate.foundations.Color
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton
import kotlin.reflect.jvm.jvmName

private val IMAGE_OVERLAY = OverlayElement(
    color = ColorTokenKey.CORE_SURFACE_ENABLED,
    opacity = Opacity.OPACITY_5,
)

@Singleton
class BrandReviewBannerComponentFactory @Inject internal constructor(
    private val urlFactoryBuilder: UrlFactory.Builder.Provider,
    private val settings: Settings,
) {
    fun buildComponent(
        title: String,
        productImages: List<Image>,
        ctaLink: String,
        onClickEventName: String,
        requestId: String?,
        loggingData: ComponentLoggingData?,
        milestone: UserMilestone,
    ): Component {
        val titleElement = TextElement(
            text = title,
            style = TextElement.TextElementStyle(
                type = TextStyleType.SUBHEADING,
                color = ColorTokenKey.CORE_TEXT_PRIMARY,
                decorator = TextElement.TextDecorator.EMPHASIS,
            ),
        )
        val brandReviewBannerComponent = BrandReviewBannerComponent(
            title = titleElement,
            titleText = createTitleText(title),
            images = productImages.map { image ->
                ImageElement(
                    image = image,
                    onClick = componentLevelOnClickActions(ctaLink),
                    cornerRadius = Radius.RADIUS_S,
                    overlay = IMAGE_OVERLAY,
                )
            },
            reviewLinks = createReviewLinks(ctaLink),
            onClick = componentLevelOnClickActions(ctaLink),
            style = BrandReviewBannerComponent.BrandReviewBannerStyle(
                cornerRadius = Radius.RADIUS_M,
            ).withBackgroundColor(ServerColor(slateColor = Color.SURFACE_PRIMARY)),
        )

        val container = SDUIComponentContainerFactory.createContainer(
            componentType = BrandReviewBannerComponent::class.jvmName,
            styleSpec = SDUIComponentContainerFactory.ComponentContainerStyleSpec(
                horizontalSpacing = SDUIComponentContainerFactory.HorizontalSpacing.SimpleSpacing(
                    horizontalSpacing = Spacing.R,
                ),
            ),
            loggingSpec = SDUIComponentContainerFactory.ComponentLoggingSpec(
                componentName = onClickEventName,
                componentInstanceIdentifier = loggingData?.componentInstanceIdentifier,
                requiredForPageLoadAnalytics = false,
                requestId = requestId,
            ),
            onView = listOf(
                Action(
                    recordMilestone = RecordMilestoneAction(
                        milestone = milestone.retailerMilestone,
                        milestoneName = milestone.retailerMilestone?.name,
                    ),
                ),
            ),
        )

        return container.copy(
            viewports = listOf(WebClientSize.MOBILE),
            brandReviewBannerComponent = brandReviewBannerComponent,
            loadingState = Component.LoadingState.LOADED,
        )
    }

    private fun createTitleText(title: String): ResponsiveSDUIText? {
        if (!settings.get(DUAL_WRITE_SDUI_TEXT_SIBLINGS_261106)) return null

        return ResponsiveSDUIText(
            mobileAndAbove = SDUITextFactory.createSDUIText(
                content = title,
                type = TextStyleType.SUBHEADING,
                color = ColorTokenKey.CORE_TEXT_PRIMARY,
                decorators = listOf(TextDecorator.EMPHASIS),
            ),
        )
    }

    private fun createReviewLinks(ctaLink: String): List<BrandReviewBannerComponent.ReviewLinkComponent> {
        val urlFactory = urlFactoryBuilder.get().build(viewOnTheWeb = true)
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

    private fun componentLevelOnClickActions(ctaLink: String): List<Action> {
        return listOf(
            Action(navigate = NavigateAction(link = ctaLink)),
            Action(dismiss = DismissAction()),
        )
    }
}
