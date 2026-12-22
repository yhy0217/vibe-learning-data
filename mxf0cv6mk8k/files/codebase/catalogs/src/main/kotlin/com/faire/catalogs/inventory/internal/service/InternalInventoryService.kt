package com.faire.catalogs.inventory.internal.service

import com.faire.api.ApiException.Companion.notFound
import com.faire.catalogs.inventory.api.BrandReferenceFetcher
import com.faire.catalogs.inventory.api.InventoryAndStateUpdate
import com.faire.catalogs.inventory.api.InventoryProductOptionReferenceFetcher
import com.faire.catalogs.inventory.api.InventoryQuantityReader
import com.faire.catalogs.inventory.api.ProductInventoryManager
import com.faire.catalogs.product_change_history.api.ProductChangeSourceContext
import com.faire.catalogs.products.inventory.InternalResetAvailableInventoryLevelsRequestValidator
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.mapToSet
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.metrics.MetricsClient
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.product.ProductCreationSource
import com.faire.products.inventory.InventoryQuantity
import jakarta.inject.Inject
import jakarta.inject.Singleton

// TODO (Raf): this should be a set of values for a tag on the single metric
//    Also set up an alert for these metric
private const val METRICS_PREFIX = "InternalInventoryApi.updates"
private const val TOTAL_UPDATES_METRIC = "$METRICS_PREFIX.total"
private const val REDUNDANT_UPDATES_METRIC = "$METRICS_PREFIX.redundant"
private const val UPDATES_NULL_METRIC = "$METRICS_PREFIX.null"

/**
 * Provides inventory operations for internal s2s calls.
 */
@Singleton
@TagProductArea(ProductArea.INTERNAL_API_INVENTORY)
internal class InternalInventoryService @Inject constructor(
    private val transactor: Transactor,
    private val productInventoryManager: ProductInventoryManager,
    private val metricsClient: MetricsClient,
    private val brandDataFetcher: BrandReferenceFetcher,
    private val productOptionReferenceFetcher: InventoryProductOptionReferenceFetcher,
    private val productChangeSourceContext: ProductChangeSourceContext,
    private val inventoryQuantityReader: InventoryQuantityReader,
) {
    fun updateInventoryLevels(
        brandToken: Token<BRAND>,
        validatedInventoryUpdates: List<InternalResetAvailableInventoryLevelsRequestValidator.ValidatedInventoryUpdate>,
        changeSource: ProductCreationSource?,
    ) {
        productChangeSourceContext.withChangeSource(changeSource) {
            transactor.callPrimary { session ->
                val inventoryAndStateUpdates = getValidatedInventoryAndStateUpdates(
                    session = session,
                    brandToken = brandToken,
                    validatedInventoryUpdates = validatedInventoryUpdates,
                )
                productInventoryManager.updateAvailableInventoryAndStates(session, inventoryAndStateUpdates, changeSource)
            }
        }
    }

    private fun getValidatedInventoryAndStateUpdates(
        session: ReadSession,
        brandToken: Token<BRAND>,
        validatedInventoryUpdates: List<InternalResetAvailableInventoryLevelsRequestValidator.ValidatedInventoryUpdate>,
    ): List<InventoryAndStateUpdate> {
        if (!brandDataFetcher.existsWithToken(session, brandToken)) throw notFound(brandToken)

        val optionTokens = validatedInventoryUpdates.mapToSet { it.productOptionToken }
        val productOptionsByToken = productOptionReferenceFetcher.findByTokensAndAssociate(session, optionTokens)
        val quantitiesByOption = inventoryQuantityReader.getQuantitiesInSession(
            session = session,
            productOptionTokens = optionTokens,
        )

        return validatedInventoryUpdates.mapNotNull { inventoryUpdate ->
            val productOption = productOptionsByToken[inventoryUpdate.productOptionToken]

            if (productOption == null || productOption.brandToken != brandToken) {
                throw notFound(inventoryUpdate.productOptionToken.id)
            }

            val existingAvailableQuantity = quantitiesByOption[productOption.token]?.available
            val newAvailableQuantity = inventoryUpdate.availableQuantity

            metricsClient.incrementCounter(TOTAL_UPDATES_METRIC)

            if (existingAvailableQuantity == newAvailableQuantity) {
                metricsClient.incrementCounter(REDUNDANT_UPDATES_METRIC)
                return@mapNotNull null // skip redundant updates
            } else if (newAvailableQuantity is InventoryQuantity.Untracked) {
                metricsClient.incrementCounter(UPDATES_NULL_METRIC)
            }

            InventoryAndStateUpdate(
                productOptionToken = productOption.token,
                inventoryQuantity = newAvailableQuantity,
                state = null,
                backorderedUntilDate = null,
            )
        }
    }
}
