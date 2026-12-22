package com.faire.layout.orders

import com.faire.localization.StringTranslator
import java.util.MissingResourceException

internal object OrdersPagePosBannerCarouselCopy {
    fun bannerOnlyTitleForCompactTitle(
        compactTitle: String?,
        stringTranslator: StringTranslator,
    ): String? {
        if (compactTitle == null) {
            return null
        }

        val matchingVariant = variants.singleOrNull { variant ->
            localizedOrNull(stringTranslator, variant.compactTitleKey) == compactTitle
        } ?: return null

        return localizedOrNull(stringTranslator, matchingVariant.bannerOnlyTitleKey)
    }

    private data class Variant(
        val compactTitleKey: String,
        val bannerOnlyTitleKey: String,
    )

    private val variants: List<Variant> = listOf(
        Variant(
            compactTitleKey = COMPACT_SHOPIFY_TITLE_KEY,
            bannerOnlyTitleKey = BANNER_ONLY_SHOPIFY_TITLE_KEY,
        ),
        Variant(
            compactTitleKey = COMPACT_SQUARE_TITLE_KEY,
            bannerOnlyTitleKey = BANNER_ONLY_SQUARE_TITLE_KEY,
        ),
        Variant(
            compactTitleKey = COMPACT_LIGHTSPEED_TITLE_KEY,
            bannerOnlyTitleKey = BANNER_ONLY_LIGHTSPEED_TITLE_KEY,
        ),
        Variant(
            compactTitleKey = COMPACT_CLOVER_TITLE_KEY,
            bannerOnlyTitleKey = BANNER_ONLY_GENERIC_TITLE_KEY,
        ),
        Variant(
            compactTitleKey = COMPACT_GENERIC_TITLE_KEY,
            bannerOnlyTitleKey = BANNER_ONLY_GENERIC_TITLE_KEY,
        ),
    )

    private fun localizedOrNull(stringTranslator: StringTranslator, key: String): String? {
        return try {
            stringTranslator.get(key)
        } catch (_: MissingResourceException) {
            null
        }
    }

    private const val COMPACT_SHOPIFY_TITLE_KEY =
        "pos_banners.order_page.carousel.onboarding_cta.connect_shopify.title"
    private const val COMPACT_SQUARE_TITLE_KEY =
        "pos_banners.order_page.carousel.onboarding_cta.connect_square.title"
    private const val COMPACT_LIGHTSPEED_TITLE_KEY =
        "pos_banners.order_page.carousel.onboarding_cta.connect_lightspeed.title"
    private const val COMPACT_CLOVER_TITLE_KEY =
        "pos_banners.order_page.carousel.onboarding_cta.connect_clover.title"
    private const val COMPACT_GENERIC_TITLE_KEY =
        "pos_banners.order_page.carousel.onboarding_cta.connect.title"

    private const val BANNER_ONLY_SHOPIFY_TITLE_KEY =
        "pos_banners.order_page.promo_message.save_time.shopify"
    private const val BANNER_ONLY_SQUARE_TITLE_KEY =
        "pos_banners.order_page.promo_message.save_time.square"
    private const val BANNER_ONLY_LIGHTSPEED_TITLE_KEY =
        "pos_banners.order_page.promo_message.save_time.lightspeed"
    private const val BANNER_ONLY_GENERIC_TITLE_KEY =
        "pos_banners.order_page.promo_message.save_time"
}
