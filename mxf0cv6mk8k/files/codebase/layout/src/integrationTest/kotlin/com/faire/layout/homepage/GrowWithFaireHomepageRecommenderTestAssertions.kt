package com.faire.layout.homepage

import com.faire.proto.data.ButtonUIElement
import com.faire.proto.data.ColorTokenKey
import com.faire.proto.data.Component
import com.faire.proto.data.FaireIcon
import com.faire.proto.data.GrowWithFaireBannerComponent
import com.faire.proto.data.ResponsiveImage
import com.faire.proto.data.SDUIText.SDUITextSegment
import com.faire.proto.data.Sizing
import com.faire.proto.data.Spacing
import com.faire.proto.data.TextDecorator
import com.faire.proto.data.TextStyleType
import com.faire.proto.slate.foundations.Color
import org.assertj.core.api.Assertions.assertThat

internal fun assertBannerTitle(
    growWithFaireBannerComponent: GrowWithFaireBannerComponent?,
    webContent: String,
    mobileContent: String,
    webTextStyleType: TextStyleType,
    mobileTextStyleType: TextStyleType,
) {
    val responsiveText = growWithFaireBannerComponent!!.bannerTitle!!
    assertSDUITextSegment(
        responsiveText.mobileAndAbove!!.slateTextSegments.first(),
        content = mobileContent,
        type = mobileTextStyleType,
        color = ColorTokenKey.CORE_TEXT_PRIMARY,
    )
    assertSDUITextSegment(
        responsiveText.tabletAndAbove!!.slateTextSegments.first(),
        content = webContent,
        type = webTextStyleType,
        color = ColorTokenKey.CORE_TEXT_PRIMARY,
    )
}

internal fun assertBaseComponent(bannerComponent: Component) {
    assertThat(bannerComponent.style!!.contentWidth).isNull()
    assertThat(bannerComponent.style!!.backgroundServerColor!!.slateColor).isEqualTo(Color.EXPRESSIVE_SURFACE_YELLOW)
    assertThat(bannerComponent.style!!.backgroundColor).isEqualTo(ColorTokenKey.DECORATIVE_TINT_40)
    assertThat(bannerComponent.style!!.responsiveHorizontalSpacing!!.tabletAndAbove).isEqualTo(Spacing.R)
    assertThat(bannerComponent.style!!.responsiveTopSpacing!!.mobileAndAbove).isEqualTo(Spacing.R)
    assertThat(bannerComponent.style!!.responsiveBottomSpacing!!.mobileAndAbove).isEqualTo(Spacing.R)
    assertThat(bannerComponent.style!!.responsiveTopSpacing!!.desktopAndAbove).isEqualTo(Spacing.XL)
    assertThat(bannerComponent.style!!.responsiveBottomSpacing!!.desktopAndAbove).isEqualTo(Spacing.XL)
    assertThat(bannerComponent.isRequiredForInteractivity).isTrue()
    assertThat(bannerComponent.onView).hasSize(1)
    assertThat(bannerComponent.onView[0].logEvent!!.eventName)
        .isEqualTo("grow_with_faire-homepage_banner-action_category_impression")
}

internal fun assertBannerComponent(
    growWithFaireBannerComponent: GrowWithFaireBannerComponent?,
    enrolled: Boolean,
) {
    assertThat(growWithFaireBannerComponent).isNotNull()
    with(growWithFaireBannerComponent!!) {
        assertThat(this.enrolled).isEqualTo(enrolled)
        assertThat(this.bannerTaglinePrefix!!.icon!!.type).isEqualTo(FaireIcon.Type.GROW_WITH_FAIRE_TWINKLE)
        assertThat(this.bannerTaglinePrefix!!.icon!!.colorToken).isEqualTo(ColorTokenKey.CORE_TEXT_PRIMARY)
        assertThat(this.bannerTaglinePrefix!!.icon!!.iconSize).isEqualTo(Sizing.SIZING_S)
    }
}

internal fun assertBannerSubtitle(
    growWithFaireBannerComponent: GrowWithFaireBannerComponent,
    firstContentSegment: String?,
    secondContentSegment: String?,
) {
    if (firstContentSegment == null && secondContentSegment == null) {
        assertThat(growWithFaireBannerComponent.bannerSubtitle).isNull()
        return
    }
    val responsiveText = growWithFaireBannerComponent.bannerSubtitle!!
    assertThat(responsiveText.desktopAndAbove).isNull()

    val desktopSegments = responsiveText.tabletAndAbove!!.slateTextSegments
    assertThat(desktopSegments).hasSize(2)
    assertSDUITextSegment(
        desktopSegments[0],
        content = firstContentSegment!!,
        type = TextStyleType.PARAGRAPH,
        color = ColorTokenKey.CORE_TEXT_PRIMARY,
    )
    assertSDUITextSegment(
        desktopSegments[1],
        content = secondContentSegment!!,
        type = TextStyleType.PARAGRAPH,
        color = ColorTokenKey.CORE_TEXT_PRIMARY,
        decorator = TextDecorator.EMPHASIS,
    )

    val mobileSegments = responsiveText.mobileAndAbove!!.slateTextSegments
    assertThat(mobileSegments).hasSize(2)
    assertSDUITextSegment(
        mobileSegments[0],
        content = firstContentSegment,
        type = TextStyleType.PARAGRAPH,
        color = ColorTokenKey.CORE_TEXT_PRIMARY,
    )
    assertSDUITextSegment(
        mobileSegments[1],
        content = secondContentSegment,
        type = TextStyleType.PARAGRAPH,
        color = ColorTokenKey.CORE_TEXT_PRIMARY,
        decorator = TextDecorator.EMPHASIS,
    )
}

internal fun assertBannerTagline(
    growWithFaireBannerComponent: GrowWithFaireBannerComponent,
    desktopContent: String?,
    mobileContent: String?,
) {
    if (mobileContent == null && desktopContent == null) {
        assertThat(growWithFaireBannerComponent.bannerTagline).isNull()
        return
    }
    val responsiveText = growWithFaireBannerComponent.bannerTagline!!
    assertThat(responsiveText.tabletAndAbove).isNull()

    if (desktopContent == null) {
        assertThat(responsiveText.desktopAndAbove).isNull()
    } else {
        val desktopSegments = responsiveText.desktopAndAbove!!.slateTextSegments
        assertThat(desktopSegments).hasSize(1)

        assertSDUITextSegment(
            desktopSegments.first(),
            content = desktopContent,
            type = TextStyleType.PARAGRAPH,
            color = ColorTokenKey.CORE_TEXT_PRIMARY,
            decorator = TextDecorator.EMPHASIS,
        )
    }

    if (mobileContent == null) {
        assertThat(responsiveText.mobileAndAbove).isNull()
    } else {
        val mobileSegments = responsiveText.mobileAndAbove!!.slateTextSegments
        assertThat(mobileSegments).hasSize(1)

        assertSDUITextSegment(
            mobileSegments.first(),
            content = mobileContent,
            type = TextStyleType.PARAGRAPH,
            color = ColorTokenKey.CORE_TEXT_PRIMARY,
            decorator = TextDecorator.EMPHASIS,
        )
    }
}

internal fun assertPrimaryButton(
    growWithFaireBannerComponent: GrowWithFaireBannerComponent,
    content: String?,
    link: String?,
    variant: ButtonUIElement.ButtonVariant = ButtonUIElement.ButtonVariant.PRIMARY,
    size: ButtonUIElement.ButtonSize? = null,
    useLinkNavigation: Boolean = false,
) {
    val button = growWithFaireBannerComponent.primaryButton
    if (content.isNullOrBlank()) {
        assertThat(button).isNull()
        return
    }

    assertThat(button!!.button!!.label).isEqualTo(content)
    assertThat(button.button!!.variant).isEqualTo(variant)
    if (size != null) {
        assertThat(button.button!!.size).isEqualTo(size)
    }

    assertThat(button.onClick.first().logEvent!!.eventName)
        .isEqualTo("grow_with_faire-homepage_banner_primary_button-action_category_click")
    if (useLinkNavigation) {
        assertThat(button.onClick.last().navigate!!.link).isEqualTo(link)
    } else {
        assertThat(button.onClick.last().navigate!!.newTabLink).isEqualTo(link)
    }
}

internal fun assertTertiaryButton(
    growWithFaireBannerComponent: GrowWithFaireBannerComponent,
    content: String?,
    expectedLink: String?,
    expectedSize: ButtonUIElement.ButtonSize? = null,
    tertiaryStyleMayBePlainOrTertiary: Boolean = false,
) {
    val button = growWithFaireBannerComponent.tertiaryButton
    if (content.isNullOrBlank()) {
        assertThat(button).isNull()
        return
    }

    assertThat(button!!.button!!.label).isEqualTo(content)
    if (tertiaryStyleMayBePlainOrTertiary) {
        assertThat(button.button!!.variant).isIn(
            ButtonUIElement.ButtonVariant.TERTIARY,
            ButtonUIElement.ButtonVariant.PLAIN,
        )
    } else {
        assertThat(button.button!!.variant).isEqualTo(ButtonUIElement.ButtonVariant.PLAIN)
    }
    if (expectedSize != null) {
        assertThat(button.button!!.size).isEqualTo(expectedSize)
    }

    assertThat(button.onClick.last().navigate!!.link).isEqualTo(expectedLink)

    assertThat(button.onClick.first().logEvent!!.eventName)
        .isEqualTo("grow_with_faire-homepage_banner_tertiary_button-action_category_click")
    assertThat(button.onClick.first().logEvent!!.parameters)
        .containsOnly(expectedLink)
}

internal fun assertSDUITextSegment(
    segment: SDUITextSegment,
    content: String,
    type: TextStyleType,
    decorator: TextDecorator? = null,
    color: ColorTokenKey,
) {
    val decorators = decorator?.let { listOf(it) } ?: listOf()
    with(segment) {
        assertThat(this.content).isEqualTo(content)
        assertThat(this.type).isEqualTo(type)
        assertThat(this.decorators).isEqualTo(decorators)
        assertThat(this.color).isEqualTo(color)
        assertThat(this.textOnClick).isEmpty()
    }
}

internal fun assertImageForTabletAndAbove(
    responsiveImage: ResponsiveImage?,
    url: String?,
    width: Long?,
    height: Long?,
) {
    if (url == null) {
        assertThat(responsiveImage).isNull()
        return
    }

    assertThat(responsiveImage!!.mobileAndAbove).isNull()
    assertThat(responsiveImage.desktopAndAbove).isNull()

    assertThat(responsiveImage.tabletAndAbove).isNotNull()

    val image = responsiveImage.tabletAndAbove!!

    assertThat(image.url).isEqualTo(url)
    assertThat(image.width).isEqualTo(width)
    assertThat(image.height).isEqualTo(height)
}

internal fun assertImagesForDesktopAndMobile(
    responsiveImage: ResponsiveImage,
    desktopUrl: String?,
    desktopWidth: Long?,
    desktopHeight: Long?,
    tabletUrl: String?,
    tabletWidth: Long?,
    tabletHeight: Long?,
) {
    assertThat(responsiveImage.mobileAndAbove).isNull()

    if (tabletUrl == null) {
        assertThat(responsiveImage.tabletAndAbove).isNull()
    } else {
        val image = responsiveImage.tabletAndAbove!!
        with(image) {
            assertThat(url).isEqualTo(tabletUrl)
            assertThat(width).isEqualTo(tabletWidth)
            assertThat(height).isEqualTo(tabletHeight)
        }
    }

    if (desktopUrl == null) {
        assertThat(responsiveImage.desktopAndAbove).isNull()
    } else {
        val image = responsiveImage.desktopAndAbove!!
        with(image) {
            assertThat(url).isEqualTo(desktopUrl)
            assertThat(width).isEqualTo(desktopWidth)
            assertThat(height).isEqualTo(desktopHeight)
        }
    }
}
