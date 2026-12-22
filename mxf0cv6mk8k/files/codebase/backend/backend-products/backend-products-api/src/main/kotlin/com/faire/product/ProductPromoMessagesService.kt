// WARN: backend-product-owners guarded. This serves retailer Product Detail Page
// traffic, which belongs here. If you route brand traffic or brand-facing behavior
// through this path, explain in the PR why it belongs in backend rather than catalogs.

@file:TagProductArea(ProductArea.BRAND_PROMOS)

package com.faire.product

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.Brand
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.InformationMessage
import com.faire.proto.data.PromoDisplayText
import com.faire.proto.data.Retailer

/**
 * Assembled PDP promo messages, without the exclusivity message.
 *
 * [exclusivitySlotOpen] is true for native sessions while `PDP_EXCLUSIVITY_SHIPPING_ROW_261022` is off, so
 * the beige exclusivity banner still merges into `promoMessages`. It is false on web, when that toggle is on,
 * and under above-the-fold suppression. Callers merge through [ExclusivityMessageMerger] instead of re-deriving
 * that condition.
 */
data class ProductPromoMessagesAssembly(
    val messages: List<InformationMessage>,
    val exclusivitySlotOpen: Boolean,
    val brandPromoModalInfo: PromoDisplayText.PromoModalInfo? = null,
)

/** Service for generating the localized promo and info-text messages displayed on the PDP. */
interface ProductPromoMessagesService {
    fun getProductInfoTextMessages(
        retailer: Retailer?,
        productToken: Token<PRODUCT>,
        brand: Brand,
    ): List<InformationMessage>

    fun getProductPromoMessages(
        retailer: Retailer?,
        productToken: Token<PRODUCT>,
        brand: Brand,
        brandMinimum: FaireMoney?,
        hideBrandPromoFreeShipping: Boolean = false,
        suppressBannersUnderAboveTheFoldRedesign: Boolean,
        hasExclusivityPromoMessage: Boolean,
        includeBrandPromoModalInfo: Boolean = false,
    ): ProductPromoMessagesAssembly

    /**
     * The exclusivity promo message for this retailer/brand pair, or null when the retailer is logged out,
     * exclusivity is disabled for them, or no message applies.
     */
    fun getExclusivityPromoMessage(
        retailer: Retailer?,
        brand: Brand,
    ): InformationMessage?
}
