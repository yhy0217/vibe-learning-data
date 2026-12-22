package com.faire.catalogs.products.fulfillment.service

import com.faire.catalogs.persistence.fulfillment.entities.DbCatalogProductOptionFulfillmentStrategy
import com.faire.catalogs.persistence.fulfillment.queries.ProductOptionFulfillmentStrategyQueries
import com.faire.catalogs.persistence.queries.ProductOptionQueries
import com.faire.catalogs.proto.GetProductOptionFulfillmentStrategiesResponse
import com.faire.catalogs.proto.UpdateProductOptionFulfillmentStrategiesRequest
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.proto.products.fulfillment.ProductOptionFulfillmentStrategy
import jakarta.inject.Inject
import jakarta.inject.Singleton

@TagProductArea(ProductArea.PRODUCTS_API)
@Singleton
internal class ProductOptionFulfillmentStrategyService @Inject internal constructor(
    private val transactor: Transactor,
    private val dbCatalogProductOptionFulfillmentStrategyFactory: DbCatalogProductOptionFulfillmentStrategy.Factory,
) {
    fun getFulfillmentStrategies(
        productOptionTokens: List<Token<PRODUCT_OPTION>>,
    ): List<GetProductOptionFulfillmentStrategiesResponse.ProductOptionFulfillmentStrategyEntry> {
        if (productOptionTokens.isEmpty()) return listOf()

        val fulfillmentStrategyByToken = transactor.callReplicaReadOnly { session ->
            ProductOptionFulfillmentStrategyQueries.findStrategyByOptionTokens(session, productOptionTokens)
        }
        return productOptionTokens.map { token ->
            GetProductOptionFulfillmentStrategiesResponse.ProductOptionFulfillmentStrategyEntry(
                productOptionToken = token.id,
                fulfillmentStrategy = fulfillmentStrategyByToken[token],
            )
        }
    }

    fun getRecordedFulfillmentStrategies(
        productOptionTokens: List<Token<PRODUCT_OPTION>>,
    ): Map<Token<PRODUCT_OPTION>, ProductOptionFulfillmentStrategy> {
        if (productOptionTokens.isEmpty()) return mapOf()

        return transactor.callReplicaReadOnly { session ->
            ProductOptionFulfillmentStrategyQueries.findByOptionTokens(session, productOptionTokens)
                .associate { it.productOptionToken to it.fulfillmentStrategy }
        }
    }

    fun updateFulfillmentStrategies(
        updates: List<UpdateProductOptionFulfillmentStrategiesRequest.ProductOptionFulfillmentStrategyUpdate>,
    ) {
        transactor.callPrimary { session ->
            updateFulfillmentStrategiesInSession(
                session = session,
                strategyByOptionToken = updates.associate { update ->
                    update.productOptionToken!!.toToken<PRODUCT_OPTION>() to update.fulfillmentStrategy!!
                },
            )
        }
    }

    fun updateFulfillmentStrategiesInSession(
        session: WriteSession,
        strategyByOptionToken: Map<Token<PRODUCT_OPTION>, ProductOptionFulfillmentStrategy>,
    ) {
        val optionTokens = strategyByOptionToken.keys
        val dbExistingStrategiesByToken = ProductOptionFulfillmentStrategyQueries.findByOptionTokens(session, optionTokens)
            .associateBy { it.productOptionToken }
        val productTokenByOptionToken = ProductOptionQueries.findByTokens(session, optionTokens)
            .associate { it.token to it.productToken }
        for ((optionToken, newStrategy) in strategyByOptionToken) {
            val dbExistingStrategy = dbExistingStrategiesByToken[optionToken]
            if (dbExistingStrategy?.fulfillmentStrategy == newStrategy) continue
            if (dbExistingStrategy != null) {
                dbExistingStrategy.updateFulfillmentStrategy(newStrategy)
                session.update(dbExistingStrategy)
            } else {
                val productToken = productTokenByOptionToken.getValue(optionToken)
                dbCatalogProductOptionFulfillmentStrategyFactory.create(
                    session = session,
                    productOptionToken = optionToken,
                    productToken = productToken,
                    fulfillmentStrategy = newStrategy,
                )
            }
        }
    }
}
