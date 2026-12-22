package com.faire.carts.producers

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
import com.faire.common.Token
import com.faire.common.TokenType.BRAND_CART
import com.faire.common.UrlFactory
import com.faire.common.filterNotNullValues
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.session.CurrentUser
import com.faire.core.session.RequestInformation
import com.faire.fbf.faire_source.FaireSourceMinimumOrderAmountResolver
import com.faire.localization.DateFormatter
import com.faire.localization.FaireDateFormat
import com.faire.localization.MoneyFormatter
import com.faire.localization.MoneyFormatter.ShowCents.NONZERO
import com.faire.localization.StringTranslator
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.carts.BrandCartPreview.Tooltip
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit

@Singleton
internal class BrandCartCheckoutTooltipProducer @Inject constructor(
    private val urlFactoryBuilderProvider: UrlFactory.Builder.Provider,
    private val stringTranslator: StringTranslator,
    private val moneyFormatter: MoneyFormatter,
    private val dateFormatter: DateFormatter,
    private val actionScopedRequestInformation: ActionScopedOptional<RequestInformation>,
    private val faireSourceMinimumOrderAmountResolver: FaireSourceMinimumOrderAmountResolver,
) : Producer {
    @Produces
    fun produces(
        checkoutBlockedReasonByBrandCartToken: Map<Token<BRAND_CART>, CheckoutBlockedReason>,
        @CurrentUser currencyUnit: CurrencyUnit,
    ): Map<Token<BRAND_CART>, Tooltip> {
        if (actionScopedRequestInformation.getIfInScope()?.isMobileApp == true) return mapOf() // No tooltips on mobile

        return checkoutBlockedReasonByBrandCartToken
            .mapValues { (_, reason) -> getCheckoutTooltip(reason, currencyUnit) }
            .filterNotNullValues()
    }

    private fun getCheckoutTooltip(checkoutBlockedReason: CheckoutBlockedReason, currencyUnit: CurrencyUnit): Tooltip? {
        return when (checkoutBlockedReason) {
            is BlockedExclusivity -> {
                Tooltip(
                    message = stringTranslator.get("cart.brand_cart_checkout.disclaimer.exclusivity.message"),
                    ctaText = stringTranslator.get("cart.brand_cart_checkout.disclaimer.exclusivity.cta"),
                    ctaUrl = urlFactoryBuilderProvider.get().build(viewOnTheWeb = true)
                        .supportArticle(article = SupportArticle.EXCLUSIVITY, section = "7")
                        .toString(),
                )
            }
            is OnVacation -> {
                val vacationEndDate = dateFormatter.format(checkoutBlockedReason.vacationEndDate, FaireDateFormat.LONG_DATE_WITH_YEAR)
                Tooltip(
                    message = stringTranslator.get(
                        "cart.brand_cart_preview.checkout_tooltip.vacation.message",
                        vacationEndDate,
                    ),
                    ctaText = null,
                    ctaUrl = null,
                )
            }
            is BelowMinimum -> {
                if (checkoutBlockedReason.isFaireSourceBrand && checkoutBlockedReason.isFaireSourceRetailer) {
                    val minimum = moneyFormatter.format(
                        money = faireSourceMinimumOrderAmountResolver.getFaireSourceMinimumOrderAmount(currencyUnit),
                        showCents = NONZERO,
                    )
                    return Tooltip(
                        message = stringTranslator.get(
                            "cart.brand_cart_preview.checkout_tooltip.source_single_brand_below_minimum.message",
                            minimum,
                        ),
                        ctaText = null,
                        ctaUrl = null,
                    )
                }
                return Tooltip(
                    message = stringTranslator.get("cart.brand_cart_preview.checkout_tooltip.below_minimum.message"),
                    ctaText = null,
                    ctaUrl = null,
                )
            }
            is AboveMaximum -> {
                val amountOverMaximum = moneyFormatter.format(checkoutBlockedReason.amountOverMaximum)
                Tooltip(
                    message = stringTranslator.get(
                        "cart.brand_cart_preview.checkout_tooltip.above_maximum.message",
                        amountOverMaximum,
                    ),
                    ctaText = null,
                    ctaUrl = null,
                )
            }
            is NeedsReview -> {
                Tooltip(
                    message = stringTranslator.get("cart.brand_cart_preview.checkout_tooltip.needs_review.message"),
                    ctaText = null,
                    ctaUrl = null,
                )
            }
            is RegionRestricted -> {
                Tooltip(
                    message = stringTranslator.get("cart.brand_cart_checkout.disclaimer.region_restriction.message"),
                    ctaText = null,
                    ctaUrl = null,
                )
            }
            is PlatformRestricted -> {
                Tooltip(
                    message = stringTranslator.get("cart.brand_cart_checkout.disclaimer.platform_restriction.message"),
                    ctaText = null,
                    ctaUrl = null,
                )
            }
            is BusinessUseBuyerRestricted -> {
                Tooltip(
                    message = stringTranslator.get("cart.brand_cart_checkout.disclaimer.business_use_buyer_restriction.message"),
                    ctaText = null,
                    ctaUrl = null,
                )
            }
            is BrandInactive -> {
                Tooltip(
                    message = stringTranslator.get("cart.brand_cart_checkout.disclaimer.inactive_brand.message"),
                    ctaText = null,
                    ctaUrl = null,
                )
            }
            is NotApplicable -> null
        }
    }
}
