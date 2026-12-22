package com.faire.catalogs.products.fulfillment.service

import com.faire.api.requireRequest
import com.faire.catalogs.inventory.api.OnHandProductInventoryService
import com.faire.catalogs.persistence.fulfillment.queries.ProductOptionFulfillmentStrategyQueries
import com.faire.catalogs.persistence.queries.ProductOptionQueries
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.product.ProductCreationSource
import com.faire.products.inventory.InventoryQuantity
import com.faire.proto.products.fulfillment.ProductOptionFulfillmentStrategy.FULFILLED_BY_FAIRE_MULTI_LOCATION
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * TEMPORARY, for the Fulfilled by Faire multi-location rollout only. Its one caller is
 * InternalMoveProductOptionsToMultiLocationInventoryAction; delete both, along with
 * [OnHandProductInventoryService.resetMultiLocationOnHandUnitsInSession], once every Fulfilled by Faire brand has
 * moved.
 *
 * Writes both locations' on-hand and the new strategy in one transaction, so a failure leaves an option fully
 * unmoved and a retry starts from the same state. Options already on [FULFILLED_BY_FAIRE_MULTI_LOCATION] are
 * skipped, which makes a retry of a request that already landed a no-op.
 */
@Singleton
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class ProductOptionMultiLocationMover @Inject constructor(
    private val transactor: Transactor,
    private val onHandProductInventoryService: OnHandProductInventoryService,
    private val fulfillmentStrategyService: ProductOptionFulfillmentStrategyService,
) {
    data class OptionMove(
        val productOptionToken: Token<PRODUCT_OPTION>,
        val faireLocationOnHand: InventoryQuantity.Quantity,
        /** Null leaves the BRAND-managed location's on-hand unchanged. */
        val brandLocationOnHand: InventoryQuantity?,
    )

    fun move(productToken: Token<PRODUCT>, optionMoves: List<OptionMove>) {
        val optionTokens = optionMoves.map { it.productOptionToken }
        transactor.callPrimary { session ->
            val dbOptions = ProductOptionQueries.findByTokens(session, optionTokens)
            requireRequest(dbOptions.size == optionTokens.size && dbOptions.all { it.productToken == productToken }) {
                "Every product option must exist and belong to $productToken"
            }
            val strategyByOptionToken = ProductOptionFulfillmentStrategyQueries.findStrategyByOptionTokens(
                session,
                optionTokens,
            )
            val pendingMoves = optionMoves.filter { move ->
                strategyByOptionToken[move.productOptionToken] != FULFILLED_BY_FAIRE_MULTI_LOCATION
            }
            if (pendingMoves.isEmpty()) {
                return@callPrimary
            }

            onHandProductInventoryService.resetMultiLocationOnHandUnitsInSession(
                session = session,
                brandToken = dbOptions.first().brandToken,
                productToken = productToken,
                faireLocationOnHand = pendingMoves.associate { it.productOptionToken to it.faireLocationOnHand },
                brandLocationOnHand = pendingMoves.mapNotNull { move ->
                    move.brandLocationOnHand?.let { move.productOptionToken to it }
                }.toMap(),
                changeSource = ProductCreationSource.FULFILLED_BY_FAIRE_SOURCE,
            )
            fulfillmentStrategyService.updateFulfillmentStrategiesInSession(
                session = session,
                strategyByOptionToken = pendingMoves.associate {
                    it.productOptionToken to FULFILLED_BY_FAIRE_MULTI_LOCATION
                },
            )
        }
    }
}
