package com.faire.catalogs.products.inventory

import com.faire.common.Token
import com.faire.common.TokenType.INVENTORY_LOCATION
import com.faire.common.TokenType.PRODUCT
import com.faire.core.jobqueue.MqJob
import com.faire.product.ProductCreationSource
import org.jetbrains.annotations.VisibleForTesting

/**
 * Resets the on-hand inventory units for the product option
 */
@VisibleForTesting
data class ResetProductInventoryJob(
    val idempotenceToken: String,
    val productToken: Token<PRODUCT>,
    val quantities: List<InventoryServiceClient.OptionQuantity>,
    val changeSource: ProductCreationSource? = null,
    val inventoryLocationToken: Token<INVENTORY_LOCATION>? = null,
) : MqJob
