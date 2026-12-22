package com.faire.shipping.fulfillment.service

import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType.FULFILLMENT_PRODUCT_VENDOR_MATCHES
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.mapToSet
import com.faire.shipping.fulfillment.persistence.entities.PrepackRecipe
import org.joda.time.DateTime

data class FulfillmentCreatePrepackProductRequest(
    val vendorMatchToken: Token<FULFILLMENT_PRODUCT_VENDOR_MATCHES>,
    val productToken: Token<PRODUCT>,
    val productName: String,
    val description: String? = null,
    val madeInCountry: Country?,
    val sharedVariationLabel: String? = null,
    val sharedSku: String? = null,
    val options: List<FulfillmentCreatePrepackOption>,
) {
    init {
        require(options.isNotEmpty()) { "Prepack product request must contain at least one option" }
        require(options.all { it.quantityInRecipe > 0L }) { "Prepack option quantities must be positive" }
        require(options.mapToSet { it.productOptionToken }.size == options.size) {
            "Prepack product request must not contain duplicate option tokens"
        }
    }

    val prepackRecipe: PrepackRecipe = PrepackRecipe(
        options.associate { it.productOptionToken to it.quantityInRecipe },
    )
}

data class FulfillmentCreatePrepackOption(
    val productOptionToken: Token<PRODUCT_OPTION>,
    val quantityInRecipe: Long,
    val sizeLabel: String? = null,
    val tariffCode: String? = null,
    val wholesalePriceCents: Long? = null,
)

data class FulfillmentPrepackProductResponse(
    val vendorMatchToken: Token<FULFILLMENT_PRODUCT_VENDOR_MATCHES>,
    val vendorProductId: String,
    val vendorInventoryId: String,
    val name: String,
    val sku: String,
    val createdAt: DateTime,
    val updatedAt: DateTime,
)
