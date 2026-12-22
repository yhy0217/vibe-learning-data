// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product

import com.faire.api.requireRequest
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.CUSTOM_ARRANGEMENT)

@Singleton
internal class RealProductArrangementManager @Inject constructor(
    private val transactor: Transactor,
    private val owningBrandCache: OwningBrandCache,
    private val dbProductRelativePositionFactory: DbProductRelativePosition.Factory,
) : ProductArrangementManager {
    /**
     * This function takes a list of product tokens and arranges the brand's products such that
     * the products in productTokens are in the first N positions (in the same order that they appear in the list),
     * where N is the number of tokens provided using the makerRelativePositionMechanism.
     * All products not provided in the list will stay in their existing relative positions, starting
     * at position N+1.
     */
    override fun arrangeProductsTopDown(
        brandToken: Token<BRAND>,
        productTokens: List<Token<PRODUCT>>,
    ) {
        requireRequest(productTokens.isNotEmpty()) {
            "Cannot update product arrangement with an empty list of tokens"
        }

        val newProductTokens = owningBrandCache.getOwningBrands(productTokens)
            .filterValues { it == brandToken }

        requireRequest(newProductTokens.size == productTokens.size) {
            "Product count found in DB did not match product token count provided"
        }

        transactor.callPrimary { session ->
            // Sort the product tokens from the db by order provided in the request
            moveProductsToTop(
                session = session,
                brandToken = brandToken,
                productTokensInOrder = productTokens,
            )
        }
    }

    override fun setNewProductPosition(session: WriteSession, brandToken: Token<BRAND>, productToken: Token<PRODUCT>) {
        val dbRelativePosition = ProductRelativePositionQueries.findByProductToken(session, productToken)
        if (dbRelativePosition != null) {
            logger.info("Product already has non-default maker relative position assigned, skipping setNewProductPosition...")
            return
        }

        moveProductsToTop(
            session = session,
            brandToken = brandToken,
            productTokensInOrder = listOf(productToken),
        )
    }

    /**
     * Move given products in list to the top of the brand's product arrangement. Product arrangement
     * is used when brand decides to use arrangement
     *
     * The products will be arranged relative to the current minimum position out of all the brand's products
     *
     * The first product's position will be the first product in the arrangement, second product will be the second,
     * third as third etc.
     *
     * All products in the list will be positioned before/above other products not supplied in the list
     *
     * @see [com.faire.proto.data.ShopPreferences.useCustomProductSort]
     */
    private fun moveProductsToTop(
        session: WriteSession,
        brandToken: Token<BRAND>,
        productTokensInOrder: List<Token<PRODUCT>>,
    ) {
        // Get the product with the minimum relative maker position
        val curMinPosition = ProductRelativePositionQueries.getMinRelativePosition(session, brandToken)

        val newMinPosition = if (curMinPosition == null) {
            // No products have relative position so start at position 1
            1L
        } else {
            // One or more products have a relative position already, so start at current position minus the number
            // products we need to move
            (curMinPosition - productTokensInOrder.size.toLong())
        }

        val dbRelativePositions = ProductRelativePositionQueries.findByProductTokens(session, productTokensInOrder)
            .associateBy { it.productToken }

        // Start at current min position and increase relative position for each product we're modifying
        for ((index, productToken) in productTokensInOrder.withIndex()) {
            val newPosition = newMinPosition + index.toLong()
            val relativePosition = dbRelativePositions[productToken]

            if (relativePosition != null) {
                relativePosition.makerRelativePosition = newPosition
                session.update(relativePosition)
            } else {
                dbProductRelativePositionFactory.create(session, brandToken, productToken, newPosition)
            }
        }
    }
}
