package com.faire.shipping.fulfillment.service

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.FULFILLMENT_PRODUCT_VENDOR_MATCHES
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.mapNotNullToSet
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.products.inventory.InventoryIdempotenceTokenComputer
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState
import com.faire.settings.FulfillmentSetting.ENABLE_FBF_INVENTORY_SYNC_IN_FLIGHT_FORMULA_261117
import com.faire.settings.Settings
import com.faire.shipping.fulfillment.persistence.redis.FulfillmentInventorySyncPauseStore
import com.faire.shipping.fulfillment.service.FulfillmentInventorySyncDecisionResolver.SyncDecision
import jakarta.inject.Inject
import jakarta.inject.Singleton

internal data class FulfillmentSyncVendorQuantity(
    val optionToken: Token<PRODUCT_OPTION>,
    val vendorOnHandQuantity: Long,
)

internal data class FulfillmentSyncInventoryItem(
    val productToken: Token<PRODUCT>,
    val optionToken: Token<PRODUCT_OPTION>,
    val inventoryItem: InventoryItem,
    val vendorMatchToken: Token<FULFILLMENT_PRODUCT_VENDOR_MATCHES>? = null,
) {
    fun inFlightCases(
        inFlightCasesByMatchToken: Map<Token<FULFILLMENT_PRODUCT_VENDOR_MATCHES>, FulfillmentInFlightCases>,
    ): FulfillmentInFlightCases {
        return vendorMatchToken?.let { inFlightCasesByMatchToken[it] } ?: FulfillmentInFlightCases()
    }
}

/** Applies warehouse vendor on-hand quantities through the inventory sync decision and write path. */
@Singleton
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class FulfillmentInventorySyncApplier @Inject constructor(
    private val optionStateFetcher: FulfillmentSyncOptionStateFetcher,
    private val decisionWriter: FulfillmentSyncDecisionWriter,
    private val multiLocationContextResolver: FulfillmentMultiLocationContextResolver,
    private val inFlightQuantityReader: FulfillmentInFlightQuantityReader,
    private val inventorySyncPauseStore: FulfillmentInventorySyncPauseStore,
    private val settings: Settings,
) {
    fun syncInventoryItems(
        brandToken: Token<BRAND>,
        inventoryIdempotenceTokenComputer: InventoryIdempotenceTokenComputer,
        operation: FulfillmentInventorySyncOperation,
        products: List<Product>,
        inventoryItems: List<FulfillmentSyncInventoryItem>,
        inFlightCasesByMatchToken: Map<Token<FULFILLMENT_PRODUCT_VENDOR_MATCHES>, FulfillmentInFlightCases>? = null,
    ): Map<Token<PRODUCT_OPTION>, SyncDecision> {
        return apply(
            brandToken = brandToken,
            inventoryIdempotenceTokenComputer = inventoryIdempotenceTokenComputer,
            operation = operation,
            products = products,
            vendorQuantityByProduct = inventoryItems.groupBy({ it.productToken }) { item ->
                toVendorQuantity(item, inFlightCasesByMatchToken)
            },
        )
    }

    fun apply(
        brandToken: Token<BRAND>,
        inventoryIdempotenceTokenComputer: InventoryIdempotenceTokenComputer,
        operation: FulfillmentInventorySyncOperation,
        products: List<Product>,
        vendorQuantityByProduct: Map<Token<PRODUCT>, List<FulfillmentSyncVendorQuantity>>,
        unitMultiplierOverride: Long? = null,
    ): Map<Token<PRODUCT_OPTION>, SyncDecision> {
        if (vendorQuantityByProduct.isEmpty()) {
            return mapOf()
        }
        if (inventorySyncPauseStore.isPaused(brandToken)) {
            return mapOf()
        }

        // 1. Derive unit multipliers, allow-sales-when-out-of-stock, and the options that are still live.
        val unitMultiplierByProduct = products.associate {
            it.token!!.toToken<PRODUCT>() to (it.unitMultiplier ?: 1L)
        }
        val allowSalesWhenOutOfStockByProduct = products
            .associate { it.token!!.toToken<PRODUCT>() to (it.allowSalesWhenOutOfStock == true) }
        val nonDeletedOptionTokens = products
            .asSequence()
            .flatMap { it.options }
            .filter { it.lifecycleState != LifecycleState.SOFT_DELETED }
            .mapNotNullToSet { it.token?.toToken<PRODUCT_OPTION>() }

        // 2. Load fulfillment strategy for the options this sync can write.
        val syncableOptionTokens = vendorQuantityByProduct.values
            .asSequence()
            .flatten()
            .map { it.optionToken }
            .filter { it in nonDeletedOptionTokens }
            .toSet()
        val strategyByOptionToken = optionStateFetcher.fetchFulfillmentStrategies(syncableOptionTokens)

        // 3. Convert vendor on-hand by the unit multiplier and write one product at a time.
        val multiLocationContext = multiLocationContextResolver.resolve(
            brandToken = brandToken,
            fulfillmentStrategies = strategyByOptionToken.values,
        )
        val writtenDecisionByOptionToken = mutableMapOf<Token<PRODUCT_OPTION>, SyncDecision>()
        for ((productToken, vendorQuantities) in vendorQuantityByProduct) {
            val unitMultiplier = unitMultiplierOverride ?: unitMultiplierByProduct[productToken] ?: 1L
            val allowSalesWhenOutOfStock = allowSalesWhenOutOfStockByProduct[productToken] == true
            val decisionByOptionToken = vendorQuantities.mapNotNull { vendorQuantity ->
                val optionToken = vendorQuantity.optionToken
                if (optionToken !in syncableOptionTokens) return@mapNotNull null
                val decision = FulfillmentInventorySyncDecisionResolver.resolveSyncDecision(
                    onHandQuantity = vendorQuantity.vendorOnHandQuantity * unitMultiplier,
                    allowSalesWhenOutOfStock = allowSalesWhenOutOfStock,
                    currentStrategy = strategyByOptionToken[optionToken],
                    multiLocationContext = multiLocationContext,
                ) ?: return@mapNotNull null
                optionToken to decision
            }

            if (decisionByOptionToken.isEmpty()) {
                continue
            }

            decisionWriter.write(
                productToken = productToken,
                decisionByOptionToken = decisionByOptionToken,
                inventoryIdempotenceTokenComputer = inventoryIdempotenceTokenComputer,
                operation = operation,
            )

            writtenDecisionByOptionToken.putAll(decisionByOptionToken)
        }
        return writtenDecisionByOptionToken
    }

    fun readInFlightCases(
        brandToken: Token<BRAND>,
        vendorMatchTokens: Collection<Token<FULFILLMENT_PRODUCT_VENDOR_MATCHES>>,
    ): Map<Token<FULFILLMENT_PRODUCT_VENDOR_MATCHES>, FulfillmentInFlightCases>? {
        if (!settings.get(brandToken, ENABLE_FBF_INVENTORY_SYNC_IN_FLIGHT_FORMULA_261117)) {
            return null
        }
        return inFlightQuantityReader.sumUnshippedCasesByVendorMatch(vendorMatchTokens)
    }

    fun readShadowInFlightCases(
        vendorMatchTokens: Collection<Token<FULFILLMENT_PRODUCT_VENDOR_MATCHES>>,
    ): Map<Token<FULFILLMENT_PRODUCT_VENDOR_MATCHES>, FulfillmentInFlightCases> {
        return inFlightQuantityReader.sumUnshippedCasesByVendorMatch(vendorMatchTokens)
    }

    private fun toVendorQuantity(
        item: FulfillmentSyncInventoryItem,
        inFlightCasesByMatchToken: Map<Token<FULFILLMENT_PRODUCT_VENDOR_MATCHES>, FulfillmentInFlightCases>?,
    ): FulfillmentSyncVendorQuantity {
        if (inFlightCasesByMatchToken == null) {
            return FulfillmentSyncVendorQuantity(item.optionToken, item.inventoryItem.onHandQuantity)
        }
        return FulfillmentSyncVendorQuantity(
            optionToken = item.optionToken,
            vendorOnHandQuantity = FulfillmentOnHandCasesCalculator.onHandCases(
                item.inventoryItem,
                item.inFlightCases(inFlightCasesByMatchToken),
            ),
        )
    }
}
