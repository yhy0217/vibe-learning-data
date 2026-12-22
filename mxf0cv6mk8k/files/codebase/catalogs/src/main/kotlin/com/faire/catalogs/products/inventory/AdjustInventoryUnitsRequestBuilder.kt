@file:TagProductArea(ProductArea.INVENTORY)

package com.faire.catalogs.products.inventory

import com.faire.api.requireRequest
import com.faire.catalogs.proto.inventory.AdjustInventoryUnitsRequest
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.product.ProductCreationSource

internal object AdjustInventoryUnitsRequestBuilder {
    fun build(
        idempotenceToken: String,
        productToken: Token<PRODUCT>,
        adjustments: List<InventoryServiceClient.OptionAdjustment>,
        changeSource: ProductCreationSource?,
    ): AdjustInventoryUnitsRequest = AdjustInventoryUnitsRequest(
        idempotenceToken = idempotenceToken,
        productToken = productToken.id,
        adjustments = adjustments.groupBy { it.productOptionToken.id }.mapValues { (optionTokenId, optionAdjustments) ->
            toRequestAdjustment(optionTokenId, optionAdjustments)
        },
        changeSource = changeSource?.toProto(),
    )

    private fun toRequestAdjustment(
        optionTokenId: String,
        optionAdjustments: List<InventoryServiceClient.OptionAdjustment>,
    ): AdjustInventoryUnitsRequest.Adjustment {
        if (optionAdjustments.all { it.inventoryLocationToken != null }) {
            return AdjustInventoryUnitsRequest.Adjustment(
                locationAdjustments = optionAdjustments.map { adjustment ->
                    AdjustInventoryUnitsRequest.LocationAdjustment(
                        inventoryLocationToken = adjustment.inventoryLocationToken?.id,
                        onHand = adjustment.onHandAdjustment?.toProtoAdjustment(),
                        committed = adjustment.committedAdjustment?.toProtoAdjustment(),
                    )
                },
            )
        }
        requireRequest(optionAdjustments.size == 1) {
            "Set a location on every adjustment for $optionTokenId when it has more than one"
        }
        val adjustment = optionAdjustments.single()
        return AdjustInventoryUnitsRequest.Adjustment(
            onHand = adjustment.onHandAdjustment?.toProtoAdjustment(),
            committed = adjustment.committedAdjustment?.toProtoAdjustment(),
        )
    }
}
