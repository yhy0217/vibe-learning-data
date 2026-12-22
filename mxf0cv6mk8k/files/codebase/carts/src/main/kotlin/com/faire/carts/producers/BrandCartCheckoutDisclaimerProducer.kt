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
import com.faire.core.session.RequestInformation
import com.faire.localization.DateFormatter
import com.faire.localization.FaireDateFormat
import com.faire.localization.MoneyFormatter
import com.faire.localization.StringTranslator
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.Disclaimer
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class BrandCartCheckoutDisclaimerProducer @Inject internal constructor(
    private val stringTranslator: StringTranslator,
    private val urlFactoryBuilderProvider: UrlFactory.Builder.Provider,
    private val moneyFormatter: MoneyFormatter,
    private val dateFormatter: DateFormatter,
    private val actionScopedRequestInformation: ActionScopedOptional<RequestInformation>,
) : Producer {
    @Produces
    fun getDisclaimer(
        checkoutBlockedReasonByBrandCartToken: Map<Token<BRAND_CART>, CheckoutBlockedReason>,
    ): Map<Token<BRAND_CART>, Disclaimer> {
        return checkoutBlockedReasonByBrandCartToken.mapValues { (_, reason) -> getDisclaimer(reason) }.filterNotNullValues()
    }

    private fun getDisclaimer(checkoutBlockedReason: CheckoutBlockedReason): Disclaimer? {
        return when (checkoutBlockedReason) {
            is BlockedExclusivity -> {
                Disclaimer(
                    message = stringTranslator.get("cart.brand_cart_checkout.disclaimer.exclusivity.message"),
                    helpText = stringTranslator.get("cart.brand_cart_checkout.disclaimer.exclusivity.cta"),
                    helpLink = urlFactoryBuilderProvider.get().build(viewOnTheWeb = true)
                        .supportArticle(article = SupportArticle.EXCLUSIVITY, section = "7")
                        .toString(),
                    backgroundColor = "#F7F7F7",
                )
            }
            is AboveMaximum -> {
                val amountOverMaximum = moneyFormatter.format(checkoutBlockedReason.amountOverMaximum)
                Disclaimer(
                    message = stringTranslator.get(
                        "cart.brand_cart_checkout.disclaimer.above_maximum.message",
                        amountOverMaximum,
                    ),
                    backgroundColor = "#F7F7F7",
                )
            }
            is OnVacation -> {
                if (actionScopedRequestInformation.getIfInScope()?.isMobileApp == true) {
                    null
                } else {
                    Disclaimer(
                        message = stringTranslator.get(
                            "cart.brand_cart_checkout.disclaimer.on_vacation.message",
                            dateFormatter.format(checkoutBlockedReason.vacationEndDate, FaireDateFormat.LONG_DATE_WITH_YEAR),
                        ),
                        backgroundColor = "#F7F7F7",
                    )
                }
            }
            is RegionRestricted -> {
                Disclaimer(
                    message = stringTranslator.get("cart.brand_cart_checkout.disclaimer.region_restriction.message"),
                    backgroundColor = "#F7F7F7",
                )
            }
            is PlatformRestricted -> {
                Disclaimer(
                    message = stringTranslator.get("cart.brand_cart_checkout.disclaimer.platform_restriction.message"),
                    backgroundColor = "#F7F7F7",
                )
            }
            is BusinessUseBuyerRestricted -> {
                Disclaimer(
                    message = stringTranslator.get("cart.brand_cart_checkout.disclaimer.business_use_buyer_restriction.message"),
                    backgroundColor = "#F7F7F7",
                )
            }
            is BrandInactive -> {
                Disclaimer(
                    message = stringTranslator.get("cart.brand_cart_checkout.disclaimer.inactive_brand.message"),
                    backgroundColor = "#F7F7F7",
                )
            }
            is BelowMinimum, NeedsReview, NotApplicable -> null
        }
    }
}
