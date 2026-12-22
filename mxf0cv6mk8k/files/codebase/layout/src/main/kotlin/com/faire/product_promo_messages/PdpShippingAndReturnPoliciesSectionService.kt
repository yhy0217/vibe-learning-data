package com.faire.product_promo_messages

import com.faire.proto.data.Brand
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.InformationMessage
import com.faire.proto.data.ProductPromoMessagesResponse
import com.faire.proto.data.Retailer

/**
 * Generates the Shipping & Return Policies section of the PDP product-promo-messages response.
 *
 * This is a Layout-side port of `com.faire.product.PdpShippingAndReturnPoliciesSectionService` from the backend
 * monolith, scoped to only the `generateProductPromoMessagesResponse` behavior that the
 * `/api/v3/layout/product-promo-messages/{product_token}` endpoint needs. The monolith's `getInfoTextToDisplayInPdp`
 * method is intentionally not ported here: it backs a different, non-migrating caller
 * (`RealProductsReadService`) and depends on `ProductPromoMessagesService`, which this class does not need.
 */
interface PdpShippingAndReturnPoliciesSectionService {
    fun generateProductPromoMessagesResponse(
        retailer: Retailer?,
        brand: Brand,
        promoMessages: List<InformationMessage>,
        importShipmentInfo: String?,
        brandMinimum: FaireMoney?,
    ): ProductPromoMessagesResponse
}
