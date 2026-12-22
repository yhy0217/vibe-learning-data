package com.faire.catalogs.inventory.jobs

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.jobqueue.MqJob
import com.faire.product.ProductCreationSource
import com.faire.products.inventory.InventoryQuantity

internal data class BulkOnHandInventoryUpdateJob(
    val brandToken: Token<BRAND>,
    val onHandUpdates: List<OptionOnHandUpdate>,
    val changeSource: ProductCreationSource?,
) : MqJob {
    override val loggingMdcContext: Map<String, String>
        get() = mapOf("brandToken" to brandToken.id)

    data class OptionOnHandUpdate(
        val optionToken: Token<PRODUCT_OPTION>,
        val onHandQuantity: InventoryQuantity,
    )
}
