package com.faire.shipping.fulfillment.service

import com.faire.api.ApiException
import com.faire.common.Token
import com.faire.common.TokenType.FULFILLMENT_INBOUND_SHIPMENT_CONTAINER
import com.faire.common.getDuplicateItems
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea

private const val MAX_ITEMS_PER_DRAFT = 10_000

@TagProductArea(ProductArea.FULFILLMENT_INBOUND)
internal object FulfillmentInboundShipmentDraftValidator {
    fun validate(requestedDraft: FulfillmentInboundShipmentDraft) {
        if (requestedDraft.containers.sumOf { it.items.size } > MAX_ITEMS_PER_DRAFT) {
            throw ApiException.badRequest("A draft can have at most $MAX_ITEMS_PER_DRAFT items across all containers")
        }
        if (!requestedDraft.carrier.isNullOrBlank() && requestedDraft.containers.isEmpty()) {
            throw ApiException.badRequest("A draft needs at least one container to set a carrier")
        }
        requestedDraft.containers.forEachIndexed { containerIndex, requestedContainer ->
            val duplicateProductOptionToken = requestedContainer.items
                .map { it.productOptionToken }
                .getDuplicateItems()
                .firstOrNull()
                ?: return@forEachIndexed
            throw ApiException.badRequest(
                "Container ${containerIndex + 1} lists product option ${duplicateProductOptionToken.id} more than once",
            )
        }
    }

    fun validateContainerTokens(
        requestedDraft: FulfillmentInboundShipmentDraft,
        liveContainerTokens: Set<Token<FULFILLMENT_INBOUND_SHIPMENT_CONTAINER>>,
    ) {
        requestedDraft.containers.forEachIndexed { containerIndex, requestedContainer ->
            val containerToken = requestedContainer.inboundShipmentContainerToken ?: return@forEachIndexed
            val containerNumber = containerIndex + 1
            if (containerToken !in liveContainerTokens) {
                throw ApiException.badRequest(
                    "Container $containerNumber has token ${containerToken.id}, which is not a live container of this shipment",
                )
            }
            if (requestedDraft.containers.indexOfFirst { it.inboundShipmentContainerToken == containerToken } < containerIndex) {
                throw ApiException.badRequest("Container $containerNumber repeats container token ${containerToken.id}")
            }
        }
    }
}
