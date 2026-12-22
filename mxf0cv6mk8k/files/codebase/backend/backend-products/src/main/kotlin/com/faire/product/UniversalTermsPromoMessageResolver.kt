// WARN: backend-product-owners guarded. This serves retailer Product Detail Page
// traffic, which belongs here. If you route brand traffic or brand-facing behavior
// through this path, explain in the PR why it belongs in backend rather than catalogs.

@file:TagProductArea(ProductArea.PRODUCT_PAGE)

package com.faire.product

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.core.logging.LogMetadataKeys
import com.faire.core.logging.Logger
import com.faire.core.logging.SlowLogger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.filterActive
import com.faire.discovery_terms.DiscoveryTermsCalculator
import com.faire.infra.FaireCdns.FAIRE_IMAGE_CDN_URL
import com.faire.localization.StringTranslator
import com.faire.proto.data.InformationMessage
import com.faire.proto.data.InformationMessage.Position.BOTTOM
import com.faire.proto.data.InformationMessage.Style.REGULAR
import com.faire.proto.data.InformationMessage.Type.TERMS_AND_FREE_RETURNS_ON_FIRST_ORDER
import com.faire.proto.data.Product
import com.faire.proto.data.Retailer
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val REGULAR_COLOUR = "333333"
private const val FREE_RETURNS_ICON_PATH = "79c4227b071a4f1b1efb98995bbe5eb44abe88f9cc7a6a7091adac348a11cbaa.png"

private val slowLogger = SlowLogger(Logger.getLogger(ProductArea.PRODUCT_PAGE))

@Singleton
internal class UniversalTermsPromoMessageResolver @Inject constructor(
    private val discoveryTermsCalculator: DiscoveryTermsCalculator,
    private val stringTranslator: StringTranslator,
) {
    fun resolve(
        retailer: Retailer?,
        product: Product,
        brandToken: Token<BRAND>,
        isMobileApp: Boolean,
    ): InformationMessage? {
        if (!isMobileApp || product.nonReturnableReason != null) return null
        if (product.customizations.filterActive().any { it.required == true }) return null
        val retailerToken = retailer?.token?.toToken<RETAILER>() ?: return null
        if (!isUniversalTermsFirstOrderEligible(retailerToken, brandToken)) return null

        return InformationMessage(
            type = TERMS_AND_FREE_RETURNS_ON_FIRST_ORDER,
            style = REGULAR,
            text = stringTranslator.get("pdp.mobile.shipping_and_policies.universal_terms.first_order"),
            textColor = REGULAR_COLOUR,
            iconUrl = "$FAIRE_IMAGE_CDN_URL/fastly/$FREE_RETURNS_ICON_PATH",
            position = BOTTOM,
        )
    }

    private fun isUniversalTermsFirstOrderEligible(retailerToken: Token<RETAILER>, brandToken: Token<BRAND>): Boolean {
        return runCatching {
            discoveryTermsCalculator.isUniversalTermsFirstOrderEligible(retailerToken, brandToken)
        }.onFailure { e ->
            slowLogger.warn(
                key = "pdp-promo-messages-universal-terms-eligibility-failed",
                throwable = e,
                messageSupplier = { "Failed to resolve Universal Terms first order eligibility" },
                metadataSupplier = { mapOf(LogMetadataKeys.RETAILER_TOKEN to retailerToken.id) },
            )
        }.getOrDefault(false)
    }
}
