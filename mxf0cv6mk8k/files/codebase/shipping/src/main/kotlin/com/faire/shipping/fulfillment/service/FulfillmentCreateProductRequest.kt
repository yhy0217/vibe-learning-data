package com.faire.shipping.fulfillment.service

import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION

data class FulfillmentCreateProductRequest(
    val productToken: Token<PRODUCT>,
    val name: String,
    val description: String? = null,
    val unitMultiplier: Long,
    val madeInCountry: Country?,
    val options: List<FulfillmentCreateProductOption>,
)

data class FulfillmentCreateProductOption(
    val productOptionToken: Token<PRODUCT_OPTION>,
    val name: String,
    val hasTesters: Boolean,
    val sku: String?,
    val gtin: String?,
    val tariffCode: String?,
    val wholesalePriceCents: Long? = null,
    val fulfillmentBarcodes: List<String> = listOf(),
)
