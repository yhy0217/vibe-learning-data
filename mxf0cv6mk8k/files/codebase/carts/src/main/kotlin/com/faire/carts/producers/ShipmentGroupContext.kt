package com.faire.carts.producers

import com.faire.carts.v2.CartBrand
import com.faire.carts.v2.CartRetailer
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.product.LeadTimeBounds
import com.faire.proto.carts.BrandCart
import com.faire.settings.types.ShippingTimeEstimate

internal data class ShipmentGroupContext(
    val brandCart: BrandCart,
    val brand: CartBrand,
    val retailer: CartRetailer,
    val retailerShipToAddress: ResolvedRetailerShipToAddress,
    val cartProductLeadTimes: Map<Token<PRODUCT>, LeadTimeBounds>,
    val estimatedShippingTime: ShippingTimeEstimate?,
    val useSimplifiedShipmentFormatting: Boolean,
)
