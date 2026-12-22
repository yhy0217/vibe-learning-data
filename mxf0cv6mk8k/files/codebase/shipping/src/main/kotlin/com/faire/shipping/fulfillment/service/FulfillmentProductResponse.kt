package com.faire.shipping.fulfillment.service

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import org.joda.time.DateTime

data class FulfillmentProductResponse(
    val vendorId: String,
    val name: String,
    val options: List<FulfillmentProductOptionResponse>,
    val createdAt: DateTime,
    val updatedAt: DateTime,
)

data class FulfillmentProductOptionResponse(
    val id: Long,
    val name: String,
    val productOptionToken: Token<PRODUCT_OPTION>,
    val vendorInventoryId: String?,
    val vendorOnHandQuantity: Long?,
    val gtin: String?,
    val sku: String?,
    val createdAt: DateTime,
    val updatedAt: DateTime,
)
