package com.faire.product_detail_page.producers

import com.faire.core.inject.ActionScopedOptional
import com.faire.core.session.RequestInformation
import com.faire.localization.StringTranslator
import com.faire.pdp.product_info_messages.FirstOrderFreeShippingMessageResolver
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.promocodes.PromoCodeRetailer
import com.faire.proto.data.InformationMessage
import com.faire.proto.data.InformationMessage.Style
import com.faire.proto.data.Retailer
import com.faire.retailers.free_shipping.FirstOrderFreeShippingRule
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val REGULAR_COLOUR = "333333"
private const val MERINO_BACKGROUND_COLOUR = "f9f5f0"

/**
 * Produces the first-order free shipping promo banner, or null when it does not render.
 *
 * Only [FirstOrderFreeShippingRule] is injected, not the whole `List<FreeShippingRule>` multibinding the monolith
 * takes. [FirstOrderFreeShippingMessageResolver.shouldShowFirstOrderFreeShippingMessage] fires solely on `FIRST_ORDER_FREE_SHIPPING`, which
 * only this rule
 * emits, and the rule is a dependency-free field check. Binding the full multibinding would need
 * `CoreFreeShippingRulesModule` and every dependency the other rules pull in, none of which this producer reads.
 */
@Singleton
internal class ProductFirstOrderBenefitPromoMessageProducer @Inject constructor(
    private val stringTranslator: StringTranslator,
    private val firstOrderFreeShippingRule: FirstOrderFreeShippingRule,
    private val requestInformationProvider: ActionScopedOptional<RequestInformation>,
) : Producer {
    @Produces
    fun produces(
        retailer: Retailer?,
    ): InformationMessage? {
        val isMobileApp = requestInformationProvider.getIfInScope()?.isMobileApp == true
        val freeShippingReasons = retailer?.let { freeShippingRetailer ->
            val promoCodeRetailer = PromoCodeRetailer.fromRetailer(freeShippingRetailer)
            listOfNotNull(firstOrderFreeShippingRule.validate(promoCodeRetailer)).map { it.reason }
        } ?: listOf()

        if (
            !FirstOrderFreeShippingMessageResolver.shouldShowFirstOrderFreeShippingMessage(
                hasRetailer = retailer != null,
                isMobileApp = isMobileApp,
                validatedFreeShippingReasons = freeShippingReasons,
            )
        ) {
            return null
        }

        return InformationMessage(
            type = InformationMessage.Type.FIRST_ORDER_PROMO,
            style = Style.PROMO,
            title = stringTranslator.get("pdp_page.first_order_free_shipping_banner.title"),
            titleColor = REGULAR_COLOUR,
            text = stringTranslator.get("pdp_page.first_order_free_shipping_banner.description"),
            textColor = REGULAR_COLOUR,
            backgroundColor = MERINO_BACKGROUND_COLOUR,
            position = InformationMessage.Position.BOTTOM,
        )
    }
}
