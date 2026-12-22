package com.faire.shipping.fulfillment.persistence

import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.FULFILLMENT_CENTER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.Transactor
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentCenter
import com.faire.shipping.proto.FulfillmentVendor
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val DEFAULT_EXTERNAL_FULFILLMENT_CENTER_ID = "319"

@Singleton
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class FulfillmentCenterDbSeeder @Inject constructor(
    @CrdbDefaultCustom private val transactor: Transactor,
    private val dbFulfillmentCenterFactory: DbFulfillmentCenter.Factory,
) {
    fun seed(
        externalFulfillmentCenterId: String = DEFAULT_EXTERNAL_FULFILLMENT_CENTER_ID,
        fulfillmentVendor: FulfillmentVendor = FulfillmentVendor.SHIPBOB,
        status: DbFulfillmentCenter.Companion.Status = DbFulfillmentCenter.Companion.Status.ACTIVE,
        displayName: String? = null,
        addressToken: Token<ADDRESS>? = null,
    ): Token<FULFILLMENT_CENTER> = transactor.callPrimary { session ->
        dbFulfillmentCenterFactory.create(
            session = session,
            fulfillmentVendor = fulfillmentVendor,
            externalFulfillmentCenterId = externalFulfillmentCenterId,
            status = status,
            displayName = displayName,
            addressToken = addressToken,
        ).token
    }
}
