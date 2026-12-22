package com.faire.pdp.producers

import com.faire.localization.ImplicitLocaleStringTranslator

/**
 * Shared by the monolith's PDP producers and Layout's ports of them.
 *
 * The keys live in the `core_products` bundle, which registers itself through the
 * `StringsBundleProvider` ServiceLoader, so they resolve in any service with `core-products` on its
 * classpath rather than depending on the `pdp.*` bundles.
 */
object VerifiedPriceBadgeCopyResolver {

    data class VerifiedPriceBadgeCopy(
        val badgeLabel: String,
        val badgeDescription: String,
        val modalTitle: String,
        val modalConfirmationText: String,
    )

    fun resolveCopy(
        isMsrpVerified: Boolean,
        isWspVerified: Boolean,
        stringTranslator: ImplicitLocaleStringTranslator,
    ): VerifiedPriceBadgeCopy? {
        if (!isMsrpVerified && !isWspVerified) {
            return null
        }

        val modalConfirmationText = stringTranslator.get("products.verified_price_badge.modal_confirmation_text")
        return when {
            isMsrpVerified && isWspVerified -> VerifiedPriceBadgeCopy(
                badgeLabel = stringTranslator.get("products.verified_price_badge.both.badge_label_v2"),
                badgeDescription = stringTranslator.get("products.verified_price_badge.both.badge_description_v2"),
                modalTitle = stringTranslator.get("products.verified_price_badge.both.modal_title_v2"),
                modalConfirmationText = modalConfirmationText,
            )
            isWspVerified -> VerifiedPriceBadgeCopy(
                badgeLabel = stringTranslator.get("products.verified_price_badge.wsp.badge_label_v2"),
                badgeDescription = stringTranslator.get("products.verified_price_badge.wsp.badge_description_v2"),
                modalTitle = stringTranslator.get("products.verified_price_badge.wsp.modal_title_v2"),
                modalConfirmationText = modalConfirmationText,
            )
            else -> VerifiedPriceBadgeCopy(
                badgeLabel = stringTranslator.get("products.verified_price_badge.msrp.badge_label_v2"),
                badgeDescription = stringTranslator.get("products.verified_price_badge.msrp.badge_description"),
                modalTitle = stringTranslator.get("products.verified_price_badge.msrp.modal_title_v2"),
                modalConfirmationText = modalConfirmationText,
            )
        }
    }
}
