package com.faire.shipping.fulfillment.persistence

import com.faire.common.Token
import com.faire.common.TokenType.FULFILLMENT_PRODUCT_VENDOR_MATCHES
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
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
import org.joda.time.DateTime

@Singleton
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class FulfillmentProductVendorMatchDbSeeder @Inject constructor(
    @CrdbDefaultCustom private val transactor: Transactor,
    private val clock: Clock,
    private val dbFulfillmentProductVendorMatchesFactory: DbFulfillmentProductVendorMatches.Factory,
) {
    fun seed(
        vendorInventoryId: String,
        productToken: Token<PRODUCT> = Token.generate(),
        productOptionToken: Token<PRODUCT_OPTION>? = null,
        vendorProductId: String = vendorInventoryId,
        fulfillmentVendor: FulfillmentVendor = FulfillmentVendor.SHIPBOB,
        syncedAt: DateTime = clock.currentDateTime(),
        prepackRecipe: PrepackRecipe? = null,
    ): Token<FULFILLMENT_PRODUCT_VENDOR_MATCHES> = transactor.callPrimary { session ->
        dbFulfillmentProductVendorMatchesFactory.create(
            session = session,
            fulfillmentVendor = fulfillmentVendor,
            productToken = productToken,
            productOptionToken = productOptionToken,
            vendorProductId = vendorProductId,
            vendorInventoryId = vendorInventoryId,
            syncedAt = syncedAt,
            prepackRecipe = prepackRecipe,
        ).token
    }
}
