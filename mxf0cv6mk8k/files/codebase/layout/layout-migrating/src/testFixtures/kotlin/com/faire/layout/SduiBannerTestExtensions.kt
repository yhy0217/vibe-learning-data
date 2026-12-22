package com.faire.layout

import com.faire.proto.data.BannerComponent
import com.faire.proto.data.Component
import com.faire.proto.data.HeaderComponent
import com.faire.proto.data.MarketBannerComponent
import com.faire.proto.data.ResponsiveImage
import com.faire.proto.data.ResponsiveSDUIText
import com.faire.proto.data.ResponsiveTextElement

/**
 * Test helpers for inspecting SDUI banner-family [Component]s in migration parity tests (with
 * [SduiComponentParity]). They read whichever of the legacy/modern text fields is populated, so
 * they work for both legacy (`LayoutElement` → converter) and modern (`ComponentProducerRecommender`)
 * banners.
 */

/** Returns the banner-family kind on this component, or null when none is set. */
fun Component.bannerFamilyKind(): SduiComponentParity.BannerFamilyComponentKind? = when {
    bannerComponent != null -> SduiComponentParity.BannerFamilyComponentKind.BANNER
    headerComponent != null -> SduiComponentParity.BannerFamilyComponentKind.HEADER
    marketBannerComponent != null -> SduiComponentParity.BannerFamilyComponentKind.MARKET_BANNER
    homepageBannerCarouselComponent != null -> SduiComponentParity.BannerFamilyComponentKind.HOMEPAGE_BANNER_CAROUSEL
    brandReviewBannerComponent != null -> SduiComponentParity.BannerFamilyComponentKind.BRAND_REVIEW_BANNER
    growWithFaireBannerComponent != null -> SduiComponentParity.BannerFamilyComponentKind.GROW_WITH_FAIRE_BANNER
    else -> null
}

/**
 * Visible copy for parity comparison. Returns a [Map] for single-slot components or a [List] of maps
 * for [SduiComponentParity.BannerFamilyComponentKind.HOMEPAGE_BANNER_CAROUSEL].
 */
fun Component.bannerFamilyCopyPayload(): Any {
    return when (bannerFamilyKind() ?: error("Component has no banner-family proto populated")) {
        SduiComponentParity.BannerFamilyComponentKind.BANNER -> bannerCopy()
        SduiComponentParity.BannerFamilyComponentKind.HEADER -> headerCopy()
        SduiComponentParity.BannerFamilyComponentKind.MARKET_BANNER -> marketBannerCopy()
        SduiComponentParity.BannerFamilyComponentKind.HOMEPAGE_BANNER_CAROUSEL -> homepageBannerCarouselCopy()
        SduiComponentParity.BannerFamilyComponentKind.BRAND_REVIEW_BANNER -> brandReviewBannerCopy()
        SduiComponentParity.BannerFamilyComponentKind.GROW_WITH_FAIRE_BANNER -> growWithFaireBannerCopy()
    }
}

/** Image URLs when the component carries [BannerComponent] or [MarketBannerComponent] images. */
fun Component.bannerFamilyImageUrls(): List<String> = when (bannerFamilyKind()) {
    SduiComponentParity.BannerFamilyComponentKind.BANNER -> bannerImageUrls()
    SduiComponentParity.BannerFamilyComponentKind.MARKET_BANNER -> marketBannerImageUrls()
    else -> listOf()
}

/** The visible copy on a [BannerComponent], keyed by slot. */
fun Component.bannerCopy(): Map<String, String?> {
    val banner = bannerComponent ?: return mapOf()
    return mapOf(
        "tagline" to banner.resolvedTagline(),
        "title" to banner.resolvedTitle(),
        "subtitle" to banner.resolvedSubtitle(),
        "description" to banner.resolvedDescription(),
        "disclaimer" to banner.resolvedDisclaimer(),
        "button" to banner.resolvedButtonLabel(),
    )
}

/** Image URLs on a [BannerComponent], preferring responsive images when present. */
fun Component.bannerImageUrls(): List<String> {
    val banner = bannerComponent ?: return listOf()
    val responsive = banner.responsiveImages
    if (responsive != null) {
        return listOfNotNull(
            responsive.mobileAndAbove.firstOrNull()?.url,
            responsive.tabletAndAbove.firstOrNull()?.url,
            responsive.desktopAndAbove.firstOrNull()?.url,
        ).distinct()
    }
    return banner.images.mapNotNull { it.url }
}

/** The visible copy on a [HeaderComponent], keyed by slot. */
fun Component.headerCopy(): Map<String, String?> {
    val header = headerComponent ?: return mapOf()
    return mapOf(
        "tagline" to (header.taglineElement.joinedTextContent() ?: header.tagline?.text),
        "title" to (header.titleElement.joinedTextContent() ?: header.title?.text),
        "subtitle" to (header.subTitleElement.joinedTextContent() ?: header.subTitle?.text),
        "button" to header.resolvedButtonLabels().singleOrNull(),
        "buttons" to header.resolvedButtonLabels().joinToString(separator = "|").ifEmpty { null },
    )
}

/** The visible copy on a [MarketBannerComponent], keyed by slot. */
fun Component.marketBannerCopy(): Map<String, String?> {
    val marketBanner = marketBannerComponent ?: return mapOf()
    return mapOf(
        "tagline" to marketBanner.tagline?.text,
        "title" to marketBanner.title?.joinedTextContent(),
        "description" to marketBanner.description.joinedTextContent(),
        "button" to marketBanner.button?.text,
    )
}

/** Image URLs on a [MarketBannerComponent], from responsive logo and background icon images. */
fun Component.marketBannerImageUrls(): List<String> {
    val marketBanner = marketBannerComponent ?: return listOf()
    return listOfNotNull(
        marketBanner.primaryMarketLogo?.imageUrls(),
        marketBanner.backgroundMarketIcon?.imageUrls(),
    ).flatten().distinct()
}

/**
 * Per-item visible copy on a [com.faire.proto.data.HomepageBannerCarouselComponent], in render order.
 * Each map holds `title`, `buttonLabel`, `imageUrl`, and `wideImageUrl`.
 */
fun Component.homepageBannerCarouselCopy(): List<Map<String, String?>> {
    return homepageBannerCarouselComponent?.items.orEmpty().map { item ->
        mapOf(
            "title" to item.title,
            "buttonLabel" to item.buttonLabel,
            "imageUrl" to item.imageUrl,
            "wideImageUrl" to item.wideImageUrl,
        )
    }
}

/** The visible copy on a [BrandReviewBannerComponent], keyed by slot. */
fun Component.brandReviewBannerCopy(): Map<String, String?> {
    val banner = brandReviewBannerComponent ?: return mapOf()
    return mapOf(
        "title" to banner.title?.text,
        "reviewRatings" to banner.reviewLinks.mapNotNull { it.rating }.joinToString(separator = ",").ifEmpty { null },
        "imageUrls" to banner.images.mapNotNull { it.image?.url }.joinToString(separator = ",").ifEmpty { null },
    )
}

/** The visible copy on a [GrowWithFaireBannerComponent], keyed by slot. */
fun Component.growWithFaireBannerCopy(): Map<String, String?> {
    val banner = growWithFaireBannerComponent ?: return mapOf()
    return mapOf(
        "enrolled" to banner.enrolled?.toString(),
        "tagline" to banner.bannerTagline.joinedResponsiveTextContent(),
        "title" to banner.bannerTitle.joinedResponsiveTextContent(),
        "subtitle" to banner.bannerSubtitle?.joinedResponsiveTextContent(),
        "tip" to banner.tip?.joinedResponsiveTextContent(),
        "primaryButton" to banner.primaryButton?.button?.label,
        "tertiaryButton" to banner.tertiaryButton?.button?.label,
        "tipCta" to banner.tipCta?.button?.label,
        "progressBarStart" to banner.progressBarStartText.joinedTextContent(),
        "progressBarEnd" to banner.progressBarEndText.joinedTextContent(),
    )
}

private fun BannerComponent.resolvedTagline(): String? =
    bannerTagline.joinedTextContent() ?: tagline?.text

private fun BannerComponent.resolvedTitle(): String? =
    bannerTitle.joinedTextContent() ?: title?.text

private fun BannerComponent.resolvedSubtitle(): String? =
    bannerSubtitle.joinedTextContent() ?: subTitle?.text

private fun BannerComponent.resolvedDescription(): String? {
    val modern = bannerDescription.mapNotNull { it.joinedTextContent() }.joinToString(separator = "\n").ifEmpty { null }
    val legacy = description.mapNotNull { it.text }.joinToString(separator = "\n").ifEmpty { null }
    return modern ?: legacy
}

private fun BannerComponent.resolvedDisclaimer(): String? =
    bannerDisclaimer.joinedTextContent() ?: disclaimer?.text

private fun BannerComponent.resolvedButtonLabel(): String? =
    bannerButton?.button?.label ?: button?.text

private fun HeaderComponent.resolvedButtonLabels(): List<String> =
    buttonListElement.mapNotNull { it.button?.label }
        .ifEmpty { buttonList.mapNotNull { it.text ?: it.iconAndText?.text } }

private fun ResponsiveImage.imageUrls(): List<String> = listOfNotNull(
    mobileAndAbove?.url,
    tabletAndAbove?.url,
    desktopAndAbove?.url,
)

private fun ResponsiveTextElement?.joinedTextContent(): String? =
    this?.mobileAndAbove?.text
        ?: this?.tabletAndAbove?.text
        ?: this?.desktopAndAbove?.text

private fun List<ResponsiveTextElement>.joinedTextContent(): String? =
    mapNotNull { it.joinedTextContent() }.joinToString(separator = "\n").ifEmpty { null }

private fun ResponsiveSDUIText?.joinedResponsiveTextContent(): String? =
    this?.mobileAndAbove.joinedTextContent()
        ?: this?.tabletAndAbove.joinedTextContent()
        ?: this?.desktopAndAbove.joinedTextContent()
