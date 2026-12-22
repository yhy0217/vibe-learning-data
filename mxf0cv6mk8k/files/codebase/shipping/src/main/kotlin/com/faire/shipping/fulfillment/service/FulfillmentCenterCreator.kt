package com.faire.shipping.fulfillment.service

import com.faire.address.InternalAddressClient
import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.FULFILLMENT_CENTER
import com.faire.common.toToken
import com.faire.common.trimToNull
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.Transactor
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentCenter
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentCenterQueries
import com.faire.shipping.proto.FulfillmentVendor
import jakarta.inject.Inject
import jakarta.inject.Singleton

internal data class CreatedOrExistingFulfillmentCenter(
    val token: Token<FULFILLMENT_CENTER>,
    val addressToken: Token<ADDRESS>?,
    val externalFulfillmentCenterId: String,
    val displayName: String?,
    val created: Boolean,
)

@Singleton
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class FulfillmentCenterCreator @Inject internal constructor(
    @CrdbDefaultCustom private val transactor: Transactor,
    private val internalAddressClient: InternalAddressClient,
    private val dbFulfillmentCenterFactory: DbFulfillmentCenter.Factory,
) {
    fun createIfAbsent(
        fulfillmentVendor: FulfillmentVendor,
        vendorFulfillmentCenter: FulfillmentInboundShipmentFulfillmentCenterResponse,
    ): CreatedOrExistingFulfillmentCenter {
        val existingFulfillmentCenter = findExistingFulfillmentCenter(
            fulfillmentVendor = fulfillmentVendor,
            externalFulfillmentCenterId = vendorFulfillmentCenter.externalId,
        )
        if (existingFulfillmentCenter != null) {
            return existingFulfillmentCenter
        }

        val addressToCreate = VendorFulfillmentCenterAddressMapper.toAddressOrNull(vendorFulfillmentCenter)
            ?: error("Cannot create fulfillment center ${vendorFulfillmentCenter.externalId}: vendor address is incomplete")
        val createdAddress = internalAddressClient.createAddress(addressToCreate).address
        val addressToken = createdAddress?.token?.toToken<ADDRESS>()
            ?: error("Cannot create fulfillment center ${vendorFulfillmentCenter.externalId}: address create returned no token")

        return transactor.callPrimary { session ->
            dbFulfillmentCenterFactory.create(
                session = session,
                fulfillmentVendor = fulfillmentVendor,
                externalFulfillmentCenterId = vendorFulfillmentCenter.externalId,
                displayName = vendorFulfillmentCenter.name?.trimToNull(),
                addressToken = addressToken,
            ).toCreatedOrExistingFulfillmentCenter(created = true)
        }
    }

    private fun findExistingFulfillmentCenter(
        fulfillmentVendor: FulfillmentVendor,
        externalFulfillmentCenterId: String,
    ): CreatedOrExistingFulfillmentCenter? = transactor.callPrimaryReadOnly { session ->
        FulfillmentCenterQueries.singleOrNullByVendorAndExternalFulfillmentCenterId(
            session = session,
            fulfillmentVendor = fulfillmentVendor,
            externalFulfillmentCenterId = externalFulfillmentCenterId,
        )?.toCreatedOrExistingFulfillmentCenter(created = false)
    }
}

private fun DbFulfillmentCenter.toCreatedOrExistingFulfillmentCenter(
    created: Boolean,
): CreatedOrExistingFulfillmentCenter {
    return CreatedOrExistingFulfillmentCenter(
        token = token,
        addressToken = addressToken,
        externalFulfillmentCenterId = externalFulfillmentCenterId,
        displayName = displayName,
        created = created,
    )
}
