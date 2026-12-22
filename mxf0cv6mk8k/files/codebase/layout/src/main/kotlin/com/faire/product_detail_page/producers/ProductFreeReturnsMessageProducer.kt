package com.faire.product_detail_page.producers

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.common.toDateTime
import com.faire.common.toToken
import com.faire.core.protos.filterActive
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.core.time.Clock
import com.faire.infra.FaireCdns.FAIRE_IMAGE_CDN_URL
import com.faire.layout.settings.DarkReadAwareSettings
import com.faire.localization.StringTranslator
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.product_detail_page.UniversalTermsFirstOrderEligibilityChecker
import com.faire.product_detail_page.producers.qualifiers.PdpBrandMinimumOrderAmount
import com.faire.proto.data.Brand
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.InformationMessage
import com.faire.proto.data.InformationMessage.Style
import com.faire.proto.data.Product
import com.faire.proto.data.Retailer
import com.faire.recommendations.isNewRetailer
import com.faire.retailers.CoreRetailerSetting.FAIRE_VALUES_LOGGED_IN_BANNER_AND_PDP_261020
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val REGULAR_COLOUR = "333333"

/**
 * Produces the "eligible for free returns" message, shown only on a retailer's first order with the brand.
 *
 * Takes [Retailer] rather than the retailer token the monolith producer takes, and derives the token from it, which
 * is what the other Layout PDP producers needing a retailer token do ([RetailerShipToAddressProducer],
 * [ShippingTimeEstimateProducer], [EstimatedGetByDateRangeFormattedProducer]).
 *
 * The first-order test and Universal Terms eligibility live in [UniversalTermsFirstOrderEligibilityChecker], shared
 * with the mobile product promo messages row.
 */
@Singleton
internal class ProductFreeReturnsMessageProducer @Inject constructor(
    private val stringTranslator: StringTranslator,
    private val darkReadAwareSettings: DarkReadAwareSettings,
    private val clock: Clock,
    private val universalTermsFirstOrderEligibilityChecker: UniversalTermsFirstOrderEligibilityChecker,
) : Producer {
    @Produces
    fun produces(
        retailer: Retailer?,
        brand: Brand,
        product: Product,
        sessionData: SessionData,
        @PdpBrandMinimumOrderAmount brandMinimumOrderAmount: FaireMoney?,
    ): InformationMessage? {
        val retailerToken = retailer?.token?.toToken<RETAILER>() ?: return null
        val brandToken = brand.token!!.toToken<BRAND>()
        if (!shouldShowFreeReturnsMessage(retailerToken, brandToken, product)) return null

        val isUniversalTermsEligible = universalTermsFirstOrderEligibilityChecker.isCreditCoveringBrandMinimum(
            retailer = retailer,
            brand = brand,
            brandMinimumOrderAmount = brandMinimumOrderAmount,
        )
        val (text, tooltip) = if (isUniversalTermsEligible) {
            stringTranslator.get("pdp.shipping_and_policies.universal_terms.first_order") to
                stringTranslator.get("pdp.shipping_and_policies.free_returns.first_order.tooltip")
        } else if (isFaireValuesTreatment(retailer, sessionData)) {
            stringTranslator.get("pdp.shipping_and_policies.free_returns.first_order") to
                stringTranslator.get("pdp.shipping_and_policies.free_returns.first_order.tooltip")
        } else {
            stringTranslator.get("pdp.shipping_and_policies.free_returns") to
                stringTranslator.get("pdp.shipping_and_policies.free_returns.tooltip")
        }
        return InformationMessage(
            type = InformationMessage.Type.FREE_RETURNS_ON_FIRST_ORDER,
            style = Style.REGULAR,
            text = text,
            tooltip = tooltip,
            textColor = REGULAR_COLOUR,
            iconUrl = "$FAIRE_IMAGE_CDN_URL/fastly/" +
                "79c4227b071a4f1b1efb98995bbe5eb44abe88f9cc7a6a7091adac348a11cbaa.png",
            position = InformationMessage.Position.BOTTOM,
        )
    }

    private fun shouldShowFreeReturnsMessage(
        retailerToken: Token<RETAILER>,
        brandToken: Token<BRAND>,
        product: Product,
    ): Boolean {
        if (product.nonReturnableReason != null) return false
        // Products that must be customized are not refundable (the PDP says so), so free returns would contradict it.
        if (product.customizations.filterActive().any { it.required == true }) return false
        return universalTermsFirstOrderEligibilityChecker.isFirstOrderWithBrand(retailerToken, brandToken)
    }

    private fun isFaireValuesTreatment(retailer: Retailer?, sessionData: SessionData): Boolean {
        if (retailer == null) return false
        if (!isNewRetailer(clock.currentDateTime(), retailer.firstOrderAt?.toDateTime())) return false
        val retailerSessionData = RetailerSessionData.fromSessionData(sessionData) ?: return false
        return darkReadAwareSettings.getAndMaybeRecordAssignment(
            retailerSessionData,
            FAIRE_VALUES_LOGGED_IN_BANNER_AND_PDP_261020,
        )
    }
}
