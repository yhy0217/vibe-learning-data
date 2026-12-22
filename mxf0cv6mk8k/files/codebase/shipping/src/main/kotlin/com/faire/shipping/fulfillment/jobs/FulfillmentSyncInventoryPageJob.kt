package com.faire.shipping.fulfillment.jobs

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.jobqueue.MqJob
import com.faire.shipping.fulfillment.service.InventoryItem

data class FulfillmentSyncInventoryPageJob(
    val brandToken: Token<BRAND>,
    val pageIndex: Int,
    // Exactly one of these must be provided.
    @Deprecated("use vendorInventoryIds") val inventoryItems: List<InventoryItem>? = null,
    val vendorInventoryIds: List<String>? = null,
    val hasPrepackSyncConfig: Boolean = true,
) : MqJob
