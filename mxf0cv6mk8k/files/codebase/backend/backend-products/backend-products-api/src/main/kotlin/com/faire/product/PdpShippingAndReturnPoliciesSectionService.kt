// WARN: backend-product-owners guarded. This serves retailer Product Detail Page
// traffic, which belongs here. If you route brand traffic or brand-facing behavior
// through this path, explain in the PR why it belongs in backend rather than catalogs.

package com.faire.product

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.proto.data.Brand
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.InformationMessage
import com.faire.proto.data.ProductPromoMessagesResponse
import com.faire.proto.data.Retailer

/** Service for generating the Shipping & Return Policies section in PDP */
interface PdpShippingAndReturnPoliciesSectionService {
    fun getInfoTextToDisplayInPdp(
        retailer: Retailer?,
        productToken: Token<PRODUCT>,
        brand: Brand,
        isMobileApp: Boolean,
    ): List<InformationMessage>

    fun generateProductPromoMessagesResponse(
        retailer: Retailer?,
        brand: Brand,
        promoMessages: List<InformationMessage>,
        importShipmentInfo: String?,
        brandMinimum: FaireMoney?,
    ): ProductPromoMessagesResponse
}
