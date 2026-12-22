// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.products.inventory.committed_inventory

import com.faire.catalogs.products.inventory.InventoryServiceClient
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.INVENTORY_LOCATION
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.jobqueue.JobPublisher
import com.faire.product.ProductCreationSource
import com.faire.products.inventory.InventoryAdjustment
import com.faire.products.inventory.ProductInventoryAdjuster
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class RealProductInventoryAdjuster @Inject internal constructor(
    private val jobPublisher: JobPublisher,
) : ProductInventoryAdjuster {
    override fun adjustCommittedUnitsAsync(
        idempotenceToken: String,
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
        adjustments: Map<Token<PRODUCT_OPTION>, InventoryAdjustment.Adjustment>,
        changeSource: ProductCreationSource?,
        inventoryLocationToken: Token<INVENTORY_LOCATION>?,
    ) {
        if (adjustments.isNotEmpty()) {
            publishAdjustProductJob(
                idempotenceToken = idempotenceToken,
                productToken = productToken,
                adjustments = adjustments.map { (optionToken, adjustment) ->
                    InventoryServiceClient.OptionAdjustment(
                        optionToken,
                        onHandAdjustment = null,
                        committedAdjustment = adjustment,
                        inventoryLocationToken = inventoryLocationToken,
                    )
                },
                changeSource = changeSource,
            )
        }
    }

    override fun adjustOnHandAndCommittedUnitsEquallyAsync(
        idempotenceToken: String,
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
        adjustments: Map<Token<PRODUCT_OPTION>, InventoryAdjustment.Adjustment>,
        changeSource: ProductCreationSource?,
        inventoryLocationToken: Token<INVENTORY_LOCATION>?,
    ) {
        if (adjustments.isNotEmpty()) {
            publishAdjustProductJob(
                idempotenceToken = idempotenceToken,
                productToken = productToken,
                adjustments = adjustments.map { (optionToken, adjustment) ->
                    InventoryServiceClient.OptionAdjustment(
                        optionToken,
                        onHandAdjustment = adjustment,
                        committedAdjustment = adjustment,
                        inventoryLocationToken = inventoryLocationToken,
                    )
                },
                changeSource = changeSource,
            )
        }
    }

    override fun adjustOnHandUnitsAsync(
        idempotenceToken: String,
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
        adjustments: Map<Token<PRODUCT_OPTION>, InventoryAdjustment.Adjustment>,
        changeSource: ProductCreationSource?,
        inventoryLocationToken: Token<INVENTORY_LOCATION>?,
    ) {
        if (adjustments.isNotEmpty()) {
            publishAdjustProductJob(
                idempotenceToken = idempotenceToken,
                productToken = productToken,
                adjustments = adjustments.map { (optionToken, adjustment) ->
                    InventoryServiceClient.OptionAdjustment(
                        optionToken,
                        onHandAdjustment = adjustment,
                        committedAdjustment = null,
                        inventoryLocationToken = inventoryLocationToken,
                    )
                },
                changeSource = changeSource,
            )
        }
    }

    override fun moveCommittedUnitsAsync(
        idempotenceToken: String,
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
        unitsByOptionToken: Map<Token<PRODUCT_OPTION>, Long>,
        fromInventoryLocationToken: Token<INVENTORY_LOCATION>,
        toInventoryLocationToken: Token<INVENTORY_LOCATION>,
        changeSource: ProductCreationSource?,
    ) {
        if (unitsByOptionToken.isNotEmpty()) {
            publishAdjustProductJob(
                idempotenceToken = idempotenceToken,
                productToken = productToken,
                adjustments = unitsByOptionToken.flatMap { (optionToken, units) ->
                    listOf(
                        InventoryServiceClient.OptionAdjustment(
                            optionToken,
                            onHandAdjustment = null,
                            committedAdjustment = InventoryAdjustment.Adjustment(units),
                            inventoryLocationToken = toInventoryLocationToken,
                        ),
                        InventoryServiceClient.OptionAdjustment(
                            optionToken,
                            onHandAdjustment = null,
                            committedAdjustment = InventoryAdjustment.Adjustment(-units),
                            inventoryLocationToken = fromInventoryLocationToken,
                        ),
                    )
                },
                changeSource = changeSource,
            )
        }
    }

    private fun publishAdjustProductJob(
        idempotenceToken: String,
        productToken: Token<PRODUCT>,
        adjustments: List<InventoryServiceClient.OptionAdjustment>,
        changeSource: ProductCreationSource?,
    ) {
        jobPublisher.publish(
            AdjustProductInventoryJob(
                idempotenceToken = idempotenceToken,
                productToken = productToken,
                adjustments = adjustments,
                changeSource = changeSource,
            ),
        )
    }
}
