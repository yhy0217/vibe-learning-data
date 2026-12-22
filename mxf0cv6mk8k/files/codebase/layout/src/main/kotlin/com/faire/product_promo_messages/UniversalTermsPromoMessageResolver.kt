package com.faire.product_promo_messages

import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.core.protos.filterActive
import com.faire.infra.FaireCdns.FAIRE_IMAGE_CDN_URL
import com.faire.localization.StringTranslator
import com.faire.product_detail_page.UniversalTermsFirstOrderEligibilityChecker
import com.faire.product_promo_messages.ProductMessageStyleResolver.REGULAR_COLOUR
import com.faire.proto.data.Brand
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.InformationMessage
import com.faire.proto.data.InformationMessage.Position.BOTTOM
import com.faire.proto.data.InformationMessage.Style.REGULAR
import com.faire.proto.data.InformationMessage.Type.TERMS_AND_FREE_RETURNS_ON_FIRST_ORDER
import com.faire.proto.data.LayoutProduct
import com.faire.proto.data.Retailer
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val FREE_RETURNS_ICON_PATH = "79c4227b071a4f1b1efb98995bbe5eb44abe88f9cc7a6a7091adac348a11cbaa.png"

/**
 * Builds the mobile Universal Terms first-order row from the same eligibility the PDP free-returns message uses
 * ([UniversalTermsFirstOrderEligibilityChecker]), so both share the per-retailer cached monolith call.
 */
@Singleton
internal class UniversalTermsPromoMessageResolver @Inject constructor(
    private val universalTermsFirstOrderEligibilityChecker: UniversalTermsFirstOrderEligibilityChecker,
    private val stringTranslator: StringTranslator,
) {
    fun resolve(
        retailer: Retailer?,
        product: LayoutProduct,
        brand: Brand,
        brandMinimum: FaireMoney?,
        isMobileApp: Boolean,
    ): InformationMessage? {
        if (!isMobileApp || product.nonReturnableReason != null) return null
        if (product.customizations.filterActive().any { it.required == true }) return null
        val retailerToken = retailer?.token?.toToken<RETAILER>() ?: return null
        val brandToken = brand.token!!.toToken<BRAND>()
        if (!universalTermsFirstOrderEligibilityChecker.isFirstOrderWithBrand(retailerToken, brandToken)) return null
        val isEligible = universalTermsFirstOrderEligibilityChecker.isCreditCoveringBrandMinimum(
            retailer = retailer,
            brand = brand,
            brandMinimumOrderAmount = brandMinimum,
        )
        if (!isEligible) return null

        return InformationMessage(
            type = TERMS_AND_FREE_RETURNS_ON_FIRST_ORDER,
            style = REGULAR,
            text = stringTranslator.get("pdp.mobile.shipping_and_policies.universal_terms.first_order"),
            textColor = REGULAR_COLOUR,
            iconUrl = "$FAIRE_IMAGE_CDN_URL/fastly/$FREE_RETURNS_ICON_PATH",
            position = BOTTOM,
        )
    }
}
