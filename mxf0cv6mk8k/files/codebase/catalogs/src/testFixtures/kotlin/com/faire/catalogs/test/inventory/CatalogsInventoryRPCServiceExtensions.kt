package com.faire.catalogs.test.inventory

import com.faire.catalogs.proto.ProductCreationSource
import com.faire.catalogs.proto.inventory.CatalogsInventoryRPCServiceClient
import com.faire.catalogs.proto.inventory.InternalResetAvailableInventoryLevelsRequest
import com.faire.catalogs.proto.inventory.InternalResetAvailableInventoryLevelsResponse
import com.faire.common.Token
import com.faire.common.TokenType.BRAND

fun CatalogsInventoryRPCServiceClient.internalResetAvailableInventoryLevels(
    brandToken: Token<BRAND>,
    vararg inventoryUpdates: InternalResetAvailableInventoryLevelsRequest.OptionInventory,
    changeSource: ProductCreationSource? = null,
): InternalResetAvailableInventoryLevelsResponse = internalResetAvailableInventoryLevels(
    brandToken = brandToken,
    inventoryUpdates = inventoryUpdates.toList(),
    changeSource = changeSource,
)

fun CatalogsInventoryRPCServiceClient.internalResetAvailableInventoryLevels(
    brandToken: Token<BRAND>,
    inventoryUpdates: Iterable<InternalResetAvailableInventoryLevelsRequest.OptionInventory>,
    changeSource: ProductCreationSource? = null,
): InternalResetAvailableInventoryLevelsResponse {
    return InternalResetAvailableInventoryLevels().executeBlocking(
        InternalResetAvailableInventoryLevelsRequest(
            brandToken = brandToken.id,
            inventoryUpdates = inventoryUpdates.toList(),
            changeSource = changeSource,
        ),
    )
}
