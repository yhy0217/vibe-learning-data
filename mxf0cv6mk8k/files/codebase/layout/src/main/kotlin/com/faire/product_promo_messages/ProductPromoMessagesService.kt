package com.faire.product_promo_messages

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.layout.exclusivity.LayoutExclusivityInfoTextResolver
import com.faire.proto.data.Brand
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.InformationMessage
import com.faire.proto.data.PromoDisplayText
import com.faire.proto.data.Retailer

/**
 * Service for generating the localized promo and info-text messages displayed on the PDP.
 *
 * The monolith interface also declares `getExclusivityPromoMessage`. Here nothing outside the service needs it, so
 * both methods resolve the message through [com.faire.layout.exclusivity.LayoutExclusivityInfoTextResolver]
 * instead.
 */
internal interface ProductPromoMessagesService {
    fun getProductInfoTextMessages(
        retailer: Retailer?,
        productToken: Token<PRODUCT>,
        brand: Brand,
        brandMinimum: FaireMoney?,
    ): List<InformationMessage>

    /**
     * [suppressBannersUnderAboveTheFoldRedesign] has no default, matching the monolith: the two PDP callers pass
     * opposite values and neither should inherit one silently. Endpoint 2's direct caller passes `true`; the
     * producer-graph caller passes `false`, because that path is where the redesign re-parses the dropped
     * messages into header tag badges and shipping rows.
     */
    fun getProductPromoMessages(
        retailer: Retailer?,
        productToken: Token<PRODUCT>,
        brand: Brand,
        brandMinimum: FaireMoney?,
        hideBrandPromoFreeShipping: Boolean = false,
        suppressBannersUnderAboveTheFoldRedesign: Boolean,
        includeBrandPromoModalInfo: Boolean = false,
    ): ProductPromoMessagesAssembly
}

internal data class ProductPromoMessagesAssembly(
    val messages: List<InformationMessage>,
    val brandPromoModalInfo: PromoDisplayText.PromoModalInfo? = null,
    val exclusivity: LayoutExclusivityInfoTextResolver.Resolution? = null,
)
