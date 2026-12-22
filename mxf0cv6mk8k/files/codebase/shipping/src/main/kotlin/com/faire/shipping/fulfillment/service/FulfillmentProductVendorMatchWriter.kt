package com.faire.shipping.fulfillment.service

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.Transactor
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentProductVendorMatches
import com.faire.shipping.fulfillment.persistence.entities.PrepackRecipe
import com.faire.shipping.proto.FulfillmentVendor
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Saves the mapping between a Faire product (and its options) and the fulfillment vendor's product and variant IDs.
 *
 * Every [FulfillmentVendorClient] implementation must call this from [FulfillmentVendorClient.createVendorProduct],
 * [FulfillmentVendorClient.updateVendorProduct], and [FulfillmentVendorClient.createVendorPrepackProduct] (via
 * [savePrepackVendorMatch]) to ensure that the mappings are stored.
 */
@Singleton
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class FulfillmentProductVendorMatchWriter @Inject constructor(
    @CrdbDefaultCustom private val transactor: Transactor,
    private val dbFulfillmentProductVendorMatchesFactory: DbFulfillmentProductVendorMatches.Factory,
    private val clock: Clock,
) {
    fun saveProductVendorMatches(
        productToken: Token<PRODUCT>,
        response: FulfillmentProductResponse,
        fulfillmentVendor: FulfillmentVendor,
    ) {
        transactor.callPrimary { session ->
            // Save a match for the base product
            dbFulfillmentProductVendorMatchesFactory.createOrUpdate(
                session = session,
                fulfillmentVendor = fulfillmentVendor,
                productToken = productToken,
                productOptionToken = null,
                vendorProductId = response.vendorId,
                vendorInventoryId = response.vendorId,
                syncedAt = clock.currentDateTime(),
            )

            for (option in response.options) {
                dbFulfillmentProductVendorMatchesFactory.createOrUpdate(
                    session = session,
                    fulfillmentVendor = fulfillmentVendor,
                    productToken = productToken,
                    productOptionToken = option.productOptionToken,
                    vendorProductId = option.id.toString(),
                    vendorInventoryId = option.vendorInventoryId.toString(),
                    syncedAt = clock.currentDateTime(),
                )
            }
        }
    }

    fun savePrepackVendorMatch(
        productToken: Token<PRODUCT>,
        prepackRecipe: PrepackRecipe,
        response: FulfillmentPrepackProductResponse,
        fulfillmentVendor: FulfillmentVendor,
    ) {
        transactor.callPrimary { session ->
            val existing = session.getByToken(DbFulfillmentProductVendorMatches::class, response.vendorMatchToken)
            if (existing == null) {
                dbFulfillmentProductVendorMatchesFactory.create(
                    session = session,
                    fulfillmentVendor = fulfillmentVendor,
                    productToken = productToken,
                    productOptionToken = null,
                    vendorProductId = response.vendorProductId,
                    vendorInventoryId = response.vendorInventoryId,
                    syncedAt = clock.currentDateTime(),
                    token = response.vendorMatchToken,
                    prepackRecipe = prepackRecipe,
                )
            } else {
                check(!existing.isDeleted) { "Cannot update deleted prepack vendor match ${existing.token}" }
                existing.updateVendorIds(
                    vendorProductId = response.vendorProductId,
                    vendorInventoryId = response.vendorInventoryId,
                    syncedAt = clock.currentDateTime(),
                )
                session.update(existing)
            }
        }
    }
}
