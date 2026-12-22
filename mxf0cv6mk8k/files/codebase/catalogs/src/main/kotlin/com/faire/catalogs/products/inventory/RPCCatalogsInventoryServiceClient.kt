package com.faire.catalogs.products.inventory

import com.faire.api.requireRequest
import com.faire.catalogs.proto.inventory.CatalogsInventoryRPCServiceClient
import com.faire.catalogs.proto.inventory.InternalGetCommittedInventoryLevelsRequest
import com.faire.catalogs.proto.inventory.InternalGetInventoryLocationsRequest
import com.faire.catalogs.proto.inventory.ResetInventoryUnitsRequest
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.INVENTORY_LOCATION
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.http.safeExecute
import com.faire.core.jobqueue.JobPublisher
import com.faire.product.ProductCreationSource
import com.faire.products.inventory.InventoryQuantity
import com.faire.products.inventory.toData
import com.faire.proto.data.InventoryLocation
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class RPCCatalogsInventoryServiceClient @Inject constructor(
    private val jobPublisher: JobPublisher,
    private val catalogsInventoryRPCServiceClient: CatalogsInventoryRPCServiceClient,
) : InventoryServiceClient {

    override fun adjustInventoryUnits(
        idempotenceToken: String,
        productToken: Token<PRODUCT>,
        adjustments: List<InventoryServiceClient.OptionAdjustment>,
        changeSource: ProductCreationSource?,
        inventoryLocationToken: Token<INVENTORY_LOCATION>?,
    ) {
        requireRequest(inventoryLocationToken == null) {
            "Set a location on each adjustment instead of the request-level location"
        }
        val request = AdjustInventoryUnitsRequestBuilder.build(
            idempotenceToken = idempotenceToken,
            productToken = productToken,
            adjustments = adjustments,
            changeSource = changeSource,
        )
        catalogsInventoryRPCServiceClient.AdjustInventoryUnits().safeExecute(request) { _, e -> throw e }
    }

    override fun resetInventoryUnits(
        idempotenceToken: String,
        productToken: Token<PRODUCT>,
        quantities: List<InventoryServiceClient.OptionQuantity>,
        changeSource: ProductCreationSource?,
        inventoryLocationToken: Token<INVENTORY_LOCATION>?,
    ) {
        catalogsInventoryRPCServiceClient.ResetInventoryUnits().safeExecute(
            request = ResetInventoryUnitsRequest(
                idempotenceToken = idempotenceToken,
                productToken = productToken.id,
                quantities = quantities.associate { quantity ->
                    quantity.productOptionToken.id to ResetInventoryUnitsRequest.Quantity(
                        onHand = quantity.onHandQuantity?.toProto(),
                        committed = quantity.committedQuantity?.toProto(),
                    )
                },
                changeSource = changeSource?.toProto(),
                inventoryLocationToken = inventoryLocationToken?.id,
            ),
        ) { _, e -> throw e }
    }

    override fun getCommittedUnits(
        productOptionTokens: Set<Token<PRODUCT_OPTION>>,
    ): Map<Token<PRODUCT_OPTION>, InventoryQuantity.Quantity> {
        if (productOptionTokens.isEmpty()) return mapOf()

        val response = catalogsInventoryRPCServiceClient.InternalGetCommittedInventoryLevels().safeExecute(
            request = InternalGetCommittedInventoryLevelsRequest(
                productOptionTokens = productOptionTokens.map { it.id },
            ),
        ) { _, e -> throw e }

        return response.committedUnitsByProductOptionToken.entries.associate { (productOptionToken, committed) ->
            val quantity = committed.toData()
            check(quantity is InventoryQuantity.Quantity) {
                "Committed units for $productOptionToken must be a quantity, got $quantity"
            }
            productOptionToken.toToken<PRODUCT_OPTION>() to quantity
        }
    }

    override fun getLocationCommittedUnits(
        productOptionTokens: Set<Token<PRODUCT_OPTION>>,
    ): Map<Token<INVENTORY_LOCATION>, Map<Token<PRODUCT_OPTION>, InventoryQuantity.Quantity>> {
        if (productOptionTokens.isEmpty()) return mapOf()

        val response = catalogsInventoryRPCServiceClient.InternalGetCommittedInventoryLevels().safeExecute(
            request = InternalGetCommittedInventoryLevelsRequest(
                productOptionTokens = productOptionTokens.map { it.id },
            ),
        ) { _, e -> throw e }

        return response.locationCommittedUnits
            .map { locationCommittedUnits ->
                val productOptionToken = checkNotNull(locationCommittedUnits.productOptionToken)
                val inventoryLocationToken = checkNotNull(locationCommittedUnits.inventoryLocationToken)
                val quantity = checkNotNull(locationCommittedUnits.committedUnits).toData()
                check(quantity is InventoryQuantity.Quantity) {
                    "Committed units for $productOptionToken at $inventoryLocationToken must be a quantity, " +
                        "got $quantity"
                }
                Triple(
                    inventoryLocationToken.toToken<INVENTORY_LOCATION>(),
                    productOptionToken.toToken<PRODUCT_OPTION>(),
                    quantity,
                )
            }
            .groupBy(
                keySelector = { (inventoryLocationToken, _, _) -> inventoryLocationToken },
                valueTransform = { (_, productOptionToken, quantity) -> productOptionToken to quantity },
            )
            .mapValues { (_, committedUnitsByProductOptionToken) -> committedUnitsByProductOptionToken.toMap() }
    }

    override fun getInventoryLocations(
        brandToken: Token<BRAND>,
        managedBy: InventoryLocation.ManagedBy?,
    ): List<InventoryLocation> {
        val response = catalogsInventoryRPCServiceClient.InternalGetInventoryLocations().safeExecute(
            request = InternalGetInventoryLocationsRequest(brandToken = brandToken.id, managedBy = managedBy),
        ) { _, e -> throw e }

        return response.inventoryLocations
    }

    override fun resetInventoryUnitsAsync(
        idempotenceToken: String,
        productToken: Token<PRODUCT>,
        quantities: List<InventoryServiceClient.OptionQuantity>,
        changeSource: ProductCreationSource?,
        inventoryLocationToken: Token<INVENTORY_LOCATION>?,
    ) {
        // This implementation is actually common between all. There's no difference between RPC and local
        // as the implementation of this job will call [resetInventoryUnits].
        jobPublisher.publish(
            ResetProductInventoryJob(
                idempotenceToken = idempotenceToken,
                productToken = productToken,
                quantities = quantities,
                changeSource = changeSource,
                inventoryLocationToken = inventoryLocationToken,
            ),
        )
    }
}
