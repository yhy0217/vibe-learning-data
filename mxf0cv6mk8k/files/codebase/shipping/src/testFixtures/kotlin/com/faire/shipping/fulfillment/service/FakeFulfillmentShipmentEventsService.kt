package com.faire.shipping.fulfillment.service

import com.faire.common.Token
import com.faire.common.TokenType.FULFILLMENT_ORDER
import com.faire.common.TokenType.FULFILLMENT_REQUEST
import com.faire.common.TokenType.FULFILLMENT_SHIPMENT
import com.faire.common.test.ResettableFake
import com.faire.proto.data.FaireMoney
import com.faire.shipping.fulfillment.service.FulfillmentShipmentEventsService.ShippedFulfillmentProductIdentifier
import com.faire.shipping.fulfillment.service.FulfillmentShipmentEventsService.ShippedFulfillmentShipment
import com.faire.shipping.proto.FulfillmentVendor
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

@Singleton
internal class FakeFulfillmentShipmentEventsService @Inject constructor() : FulfillmentShipmentEventsService, ResettableFake {
    private val createdShipments = mutableListOf<CreatedShipment>()
    private val onHoldUpdatesByToken = mutableListOf<OnHoldUpdateByToken>()
    private val cancelUpdatesByToken = mutableListOf<CancelUpdateByToken>()
    private val deliveredUpdatesByToken = mutableListOf<DeliveredUpdateByToken>()
    private val tokensByVendorAndExternalShipmentId =
        mutableMapOf<FulfillmentVendor, MutableMap<String, Token<FULFILLMENT_SHIPMENT>>>()
    private var createdShipmentLinker: ((ShippedFulfillmentShipment) -> Token<FULFILLMENT_SHIPMENT>?)? = null

    var shouldThrowException: Boolean = false
    var exceptionToThrow: Exception = RuntimeException("Test exception")
    private var nextDeliveredUpdateException: Exception? = null
    private val exceptionsByExternalShipmentId = mutableMapOf<String, Exception>()
    private val oneShotExceptionsByExternalShipmentId = mutableMapOf<String, Exception>()
    private val recordedBackendShipmentsCalls = mutableListOf<BackendShipmentsCall>()
    private var backendShipmentsException: Exception? = null

    override fun createFulfillmentShipmentAndLinkRelatedEntities(
        fulfillmentRequestToken: Token<FULFILLMENT_REQUEST>,
        fulfillmentVendor: FulfillmentVendor,
        shipment: ShippedFulfillmentShipment,
    ): Token<FULFILLMENT_SHIPMENT> {
        val exceptionForShipment = oneShotExceptionsByExternalShipmentId.remove(shipment.externalShipmentId)
            ?: exceptionsByExternalShipmentId[shipment.externalShipmentId]
        if (exceptionForShipment != null) {
            throw exceptionForShipment
        }
        if (shouldThrowException) {
            throw exceptionToThrow
        }
        val token = createdShipmentLinker?.invoke(shipment) ?: Token.generate<FULFILLMENT_SHIPMENT>()
        createdShipments.add(
            CreatedShipment(
                fulfillmentRequestToken = fulfillmentRequestToken,
                fulfillmentVendor = fulfillmentVendor,
                externalShipmentId = shipment.externalShipmentId,
                trackingNumber = shipment.trackingNumber,
                carrier = shipment.carrier,
                fulfillmentPrice = shipment.fulfillmentPrice,
                shippedFulfillmentProductIdentifiers = shipment.shippedFulfillmentProductIdentifiers,
                createdToken = token,
            ),
        )
        return token
    }

    override fun createBackendShipments(
        fulfillmentOrderToken: Token<FULFILLMENT_ORDER>,
        fulfillmentRequestToken: Token<FULFILLMENT_REQUEST>,
        fulfillmentVendor: FulfillmentVendor,
        fulfillmentShipments: List<ShippedFulfillmentShipment>,
    ) {
        val exception = backendShipmentsException
        if (exception != null) {
            throw exception
        }
        recordedBackendShipmentsCalls.add(
            BackendShipmentsCall(
                fulfillmentOrderToken = fulfillmentOrderToken,
                fulfillmentRequestToken = fulfillmentRequestToken,
                externalShipmentIds = fulfillmentShipments.map { it.externalShipmentId },
            ),
        )
    }

    override fun setOnHoldByToken(fulfillmentShipmentToken: Token<FULFILLMENT_SHIPMENT>) {
        if (shouldThrowException) {
            throw exceptionToThrow
        }
        onHoldUpdatesByToken.add(OnHoldUpdateByToken(fulfillmentShipmentToken))
    }

    override fun cancelByToken(fulfillmentShipmentToken: Token<FULFILLMENT_SHIPMENT>) {
        if (shouldThrowException) {
            throw exceptionToThrow
        }
        cancelUpdatesByToken.add(CancelUpdateByToken(fulfillmentShipmentToken))
    }

    override fun findShipmentTokenByVendorAndExternalShipmentId(
        fulfillmentVendor: FulfillmentVendor,
        externalShipmentId: String,
    ): Token<FULFILLMENT_SHIPMENT>? {
        return tokensByVendorAndExternalShipmentId[fulfillmentVendor]?.get(externalShipmentId)
    }

    override fun advanceToDelivered(
        fulfillmentShipmentToken: Token<FULFILLMENT_SHIPMENT>,
        deliveredAt: DateTime,
    ) {
        if (shouldThrowException) {
            throw exceptionToThrow
        }
        val exception = nextDeliveredUpdateException
        if (exception != null) {
            nextDeliveredUpdateException = null
            throw exception
        }
        deliveredUpdatesByToken.add(DeliveredUpdateByToken(fulfillmentShipmentToken, deliveredAt))
    }

    fun registerShipmentToken(
        fulfillmentVendor: FulfillmentVendor,
        externalShipmentId: String,
        token: Token<FULFILLMENT_SHIPMENT>,
    ) {
        tokensByVendorAndExternalShipmentId.getOrPut(fulfillmentVendor) { mutableMapOf() }[externalShipmentId] = token
    }

    fun linkCreatedShipmentsWith(linker: (ShippedFulfillmentShipment) -> Token<FULFILLMENT_SHIPMENT>?) {
        createdShipmentLinker = linker
    }

    fun getCreatedShipments(): List<CreatedShipment> = createdShipments.toList()

    fun getBackendShipmentsCalls(): List<BackendShipmentsCall> = recordedBackendShipmentsCalls.toList()

    fun throwExceptionOnBackendShipments(exception: Exception) {
        backendShipmentsException = exception
    }

    fun throwExceptionOnNextDeliveredUpdate(exception: Exception) {
        nextDeliveredUpdateException = exception
    }

    fun getOnHoldUpdatesByToken(): List<OnHoldUpdateByToken> = onHoldUpdatesByToken.toList()

    fun getCancelUpdatesByToken(): List<CancelUpdateByToken> = cancelUpdatesByToken.toList()

    fun getDeliveredUpdatesByToken(): List<DeliveredUpdateByToken> = deliveredUpdatesByToken.toList()

    override fun reset() {
        createdShipments.clear()
        onHoldUpdatesByToken.clear()
        cancelUpdatesByToken.clear()
        deliveredUpdatesByToken.clear()
        tokensByVendorAndExternalShipmentId.clear()
        createdShipmentLinker = null
        nextDeliveredUpdateException = null
        exceptionsByExternalShipmentId.clear()
        oneShotExceptionsByExternalShipmentId.clear()
        recordedBackendShipmentsCalls.clear()
        backendShipmentsException = null
        shouldThrowException = false
        exceptionToThrow = RuntimeException("Test exception")
    }

    fun throwExceptionOnNextRequest(exception: Exception = RuntimeException("Test exception")) {
        shouldThrowException = true
        exceptionToThrow = exception
    }

    fun throwExceptionForExternalShipmentId(
        externalShipmentId: String,
        exception: Exception = RuntimeException("Test exception"),
    ) {
        exceptionsByExternalShipmentId[externalShipmentId] = exception
    }

    fun throwExceptionOnceForExternalShipmentId(externalShipmentId: String, exception: Exception) {
        oneShotExceptionsByExternalShipmentId[externalShipmentId] = exception
    }

    data class CreatedShipment(
        val fulfillmentRequestToken: Token<FULFILLMENT_REQUEST>,
        val fulfillmentVendor: FulfillmentVendor,
        val externalShipmentId: String,
        val trackingNumber: String,
        val carrier: String,
        val fulfillmentPrice: FaireMoney,
        val shippedFulfillmentProductIdentifiers: List<ShippedFulfillmentProductIdentifier>,
        val createdToken: Token<FULFILLMENT_SHIPMENT>,
    )

    data class BackendShipmentsCall(
        val fulfillmentOrderToken: Token<FULFILLMENT_ORDER>,
        val fulfillmentRequestToken: Token<FULFILLMENT_REQUEST>,
        val externalShipmentIds: List<String>,
    )

    data class OnHoldUpdateByToken(
        val fulfillmentShipmentToken: Token<FULFILLMENT_SHIPMENT>,
    )

    data class CancelUpdateByToken(
        val fulfillmentShipmentToken: Token<FULFILLMENT_SHIPMENT>,
    )

    data class DeliveredUpdateByToken(
        val fulfillmentShipmentToken: Token<FULFILLMENT_SHIPMENT>,
        val deliveredAt: DateTime,
    )
}
