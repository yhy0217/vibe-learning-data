package com.faire.carts

import com.faire.carts.producers.BrandCartCheckoutBlockedReasonProducer.CheckoutBlockedReason
import com.faire.carts.producers.BrandCartCheckoutBlockedReasonProducer.CheckoutBlockedReason.AboveMaximum
import com.faire.carts.producers.BrandCartCheckoutBlockedReasonProducer.CheckoutBlockedReason.BelowMinimum
import com.faire.carts.producers.BrandCartCheckoutBlockedReasonProducer.CheckoutBlockedReason.BlockedExclusivity
import com.faire.carts.producers.BrandCartCheckoutBlockedReasonProducer.CheckoutBlockedReason.BrandInactive
import com.faire.carts.producers.BrandCartCheckoutBlockedReasonProducer.CheckoutBlockedReason.BusinessUseBuyerRestricted
import com.faire.carts.producers.BrandCartCheckoutBlockedReasonProducer.CheckoutBlockedReason.NeedsReview
import com.faire.carts.producers.BrandCartCheckoutBlockedReasonProducer.CheckoutBlockedReason.NotApplicable
import com.faire.carts.producers.BrandCartCheckoutBlockedReasonProducer.CheckoutBlockedReason.OnVacation
import com.faire.carts.producers.BrandCartCheckoutBlockedReasonProducer.CheckoutBlockedReason.PlatformRestricted
import com.faire.carts.producers.BrandCartCheckoutBlockedReasonProducer.CheckoutBlockedReason.RegionRestricted
import com.faire.common.SupportArticle
import com.faire.common.UrlFactory
import com.faire.core.money.minus
import com.faire.fbf.faire_source.FaireSourceMinimumOrderAmountResolver
import com.faire.localization.DateFormatter
import com.faire.localization.FaireDateFormat
import com.faire.localization.MoneyFormatter
import com.faire.localization.StringTranslator
import com.faire.proto.carts.BrandCartV2
import com.faire.proto.carts.FaireSourceCheckoutTooltip
import com.faire.proto.data.FaireMoney
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit

/**
 * Data needed to compute checkout tooltip for a single brand cart.
 */
internal data class BrandCartTooltipData(
    val brandName: String,
    val checkoutBlockedReason: CheckoutBlockedReason?,
)

/**
 * Service that computes the checkout blocked tooltip for a Faire Source cart.
 */
@Singleton
internal class FaireSourceCheckoutTooltipService @Inject internal constructor(
    private val urlFactoryBuilderProvider: UrlFactory.Builder.Provider,
    private val faireSourceMinimumOrderAmountResolver: FaireSourceMinimumOrderAmountResolver,
    private val dateFormatter: DateFormatter,
    private val moneyFormatter: MoneyFormatter,
    private val stringTranslator: StringTranslator,
) {

    /**
     * Because the Faire Source cart is a virtual combination of brand carts, a Faire Source cart can only be quick-checkout'd if
     * all contained carts are checkoutable.
     * The only exception is the minimum, because a different minimum applies to the Faire Source cart as a whole.
     *
     * When [multiUserSupportEnabled] is true, missing RETAILER_PLACE_ORDER and per-brand-cart NeedsReview do not
     * block the Faire Source CTA so a contributor can submit for review. Faire Source [faireSourceReviewInfo] still
     * shows the submitted tooltip when the session cannot place orders; a session that can place orders ignores it.
     */
    fun computeTooltip(
        brandCarts: List<BrandCartTooltipData>,
        faireSourceCartTotal: FaireMoney,
        currencyUnit: CurrencyUnit,
        sessionCanPlaceOrder: Boolean,
        multiUserSupportEnabled: Boolean,
        faireSourceReviewInfo: BrandCartV2.BrandCartReview?,
        isInDoubleDashWindow: Boolean,
    ): FaireSourceCheckoutTooltip? {
        // Holdback: missing RETAILER_PLACE_ORDER still blocks the CTA. Setting on skips this so a contributor can submit.
        if (!multiUserSupportEnabled && !sessionCanPlaceOrder) {
            return FaireSourceCheckoutTooltip(
                message = stringTranslator.get(
                    "cart.faire_source_brand_cart_preview.checkout_tooltip.no_checkout_permission.message",
                ),
            )
        }

        if (!sessionCanPlaceOrder && faireSourceReviewInfo?.status == BrandCartV2.ReviewStatus.NEEDS_REVIEW) {
            return FaireSourceCheckoutTooltip(
                message = stringTranslator.get(
                    "cart.brand_cart_preview.checkout_tooltip.needs_review.message",
                ),
            )
        }

        // If any brand cart is blocked by any reason other than below minimum, then we're done checking.
        // That's enough to block checkout.
        for (brandCart in brandCarts) {
            val blockedReason = brandCart.checkoutBlockedReason
            if (blockedReason is NeedsReview && multiUserSupportEnabled) {
                continue
            }
            if (blockedReason != null && blockedReason !is NotApplicable && blockedReason !is BelowMinimum) {
                return convertToTooltip(brandCart.brandName, blockedReason)
            }
        }

        // If no single brand is enough to block the checkout, we still need to check the minimum across the Faire Source cart.
        val fbfOrderMinimumThreshold = faireSourceMinimumOrderAmountResolver.getFaireSourceMinimumOrderAmount(currencyUnit)
        val amountBelowMinimum = fbfOrderMinimumThreshold - faireSourceCartTotal
        if (!isInDoubleDashWindow && (amountBelowMinimum.amountCents ?: 0) > 0) {
            return FaireSourceCheckoutTooltip(
                message = stringTranslator.get(
                    "cart.faire_source_brand_cart_preview.checkout_tooltip.below_minimum.message",
                ),
            )
        }

        // If no other reason prevents us from checking out, then we don't need to include a tooltip.
        return null
    }

    private fun convertToTooltip(brandName: String, blockedReason: CheckoutBlockedReason): FaireSourceCheckoutTooltip? {
        return when (blockedReason) {
            is NeedsReview -> {
                FaireSourceCheckoutTooltip(
                    message = stringTranslator.get(
                        "cart.faire_source_brand_cart_preview.checkout_tooltip.needs_review.message",
                        brandName,
                    ),
                )
            }
            is OnVacation -> {
                val vacationEndDate = dateFormatter.format(blockedReason.vacationEndDate, FaireDateFormat.LONG_DATE_WITH_YEAR)
                FaireSourceCheckoutTooltip(
                    message = stringTranslator.get(
                        "cart.faire_source_brand_cart_preview.checkout_tooltip.vacation.message",
                        brandName,
                        vacationEndDate,
                    ),
                )
            }
            is BlockedExclusivity -> {
                FaireSourceCheckoutTooltip(
                    message = stringTranslator.get(
                        "cart.faire_source_brand_cart_checkout.disclaimer.exclusivity.message",
                        brandName,
                    ),
                    ctaText = stringTranslator.get("cart.brand_cart_checkout.disclaimer.exclusivity.cta"),
                    ctaUrl = urlFactoryBuilderProvider.get().build(viewOnTheWeb = true)
                        .supportArticle(article = SupportArticle.EXCLUSIVITY, section = "7")
                        .toString(),
                )
            }
            is RegionRestricted -> {
                FaireSourceCheckoutTooltip(
                    message = stringTranslator.get(
                        "cart.faire_source_brand_cart_checkout.disclaimer.region_restriction.message",
                        brandName,
                    ),
                )
            }
            is PlatformRestricted -> {
                FaireSourceCheckoutTooltip(
                    message = stringTranslator.get(
                        "cart.faire_source_brand_cart_checkout.disclaimer.platform_restriction.message",
                        brandName,
                    ),
                )
            }
            is AboveMaximum -> {
                val amountOverMaximum = moneyFormatter.format(blockedReason.amountOverMaximum)
                FaireSourceCheckoutTooltip(
                    message = stringTranslator.get(
                        "cart.faire_source_brand_cart_preview.checkout_tooltip.above_maximum.message",
                        brandName,
                        amountOverMaximum,
                    ),
                )
            }
            is BusinessUseBuyerRestricted -> {
                FaireSourceCheckoutTooltip(
                    message = stringTranslator.get(
                        "cart.faire_source_brand_cart_checkout.disclaimer.business_use_buyer_restriction.message",
                        brandName,
                    ),
                )
            }
            is BelowMinimum, BrandInactive, NotApplicable -> null
        }
    }
}
