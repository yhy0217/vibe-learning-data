@file:Suppress("MustHaveTypedSessionWithDbEntity")

package com.faire.shipping.shipments.actions

import com.faire.api.ApiException.Companion.badRequest
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.SHIPMENT
import com.faire.common.toToken
import com.faire.core.cache.WireAdapter
import com.faire.core.env.Env
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.settings.Settings
import com.faire.settings.ShippingShipmentSetting.ENABLE_BRAND_PROVIDED_CARRIER_PROVIDER_RESOLUTION_261129
import com.faire.shipments.ShipmentCarrier
import com.faire.shipments.ShipmentEvent
import com.faire.shipments.factory.BrandProvidedCarrierResolver
import com.faire.shipments.factory.BrandProvidedTrackingCodeValidity
import com.faire.shipments.jobs.ShipmentRefreshPublisher
import com.faire.shipments.jobs.TrackerRefreshCandidate
import com.faire.shipments.jobs.TrackerRefreshDelays
import com.faire.shipping.authorization.ShippingOwnershipVerifier
import com.faire.shipping.persistence.entities.DbShippingShipment
import com.faire.shipping.persistence.queries.ShippingShipmentQueries
import com.faire.shipping.proto.ShipmentTrackingDataUpdate
import jakarta.inject.Inject
import jakarta.inject.Singleton

@TagProductArea(ProductArea.SHIPPING)
@Singleton
internal class ShipmentUpdater @Inject constructor(
    @CrdbDefaultCustom private val transactor: Transactor,
    private val clock: Clock,
    private val shipmentRefreshPublisher: ShipmentRefreshPublisher,
    private val wireAdapter: WireAdapter,
    private val shippingOwnershipVerifier: ShippingOwnershipVerifier,
    private val env: Env,
    private val settings: Settings,
) {

    fun updateShipmentTracking(trackingUpdates: List<ShipmentTrackingDataUpdate>): List<ShipmentEvent> {
        return transactor.callPrimary { session ->
            val trackingCodeChangedShipments = mutableListOf<DbShippingShipment>()
            val events = mutableListOf<ShipmentEvent>()

            for (shipmentUpdate in trackingUpdates) {
                val shipmentTokenString = shipmentUpdate.token
                    ?: throw badRequest("Shipment token is required")
                val shipmentToken = shipmentTokenString.toToken<SHIPMENT>()

                val dbShipment = ShippingShipmentQueries.findByTokenOrNull(session, shipmentToken)
                    ?: throw badRequest("Shipment not found", "token", shipmentToken)

                val brandOwnerToken = dbShipment.brandOwnerToken()
                    ?: throw badRequest("Shipment has no brand owner")
                shippingOwnershipVerifier.verifyBrandOwnership(brandOwnerToken)

                validateShipmentUpdate(dbShipment, shipmentUpdate)
                val trackingCodeChanged = applyShipmentUpdate(session, dbShipment, shipmentUpdate, brandOwnerToken)
                if (trackingCodeChanged) {
                    trackingCodeChangedShipments.add(dbShipment)
                }

                events.add(dbShipment.getEvent(wireAdapter))
            }

            val refreshCandidates = trackingCodeChangedShipments.map {
                TrackerRefreshCandidate(it.token, it.fulfillmentMethod, it.trackingCode)
            }
            TrackerRefreshDelays.groupByDelayHours(env, refreshCandidates).forEach { (delayHours, shipmentTokens) ->
                if (delayHours > 0) {
                    shipmentRefreshPublisher.delayedPublish(shipmentTokens, delayHours)
                } else {
                    shipmentRefreshPublisher.publish(shipmentTokens)
                }
            }

            events
        }
    }

    private fun validateShipmentUpdate(
        dbShipment: DbShippingShipment,
        shipmentUpdate: ShipmentTrackingDataUpdate,
    ) {
        if (dbShipment.deliveredAt != null) {
            throw badRequest("Can't update shipment that has already been delivered")
        }

        if (!shipmentUpdate.provider.isNullOrBlank() &&
            !shipmentUpdate.userProvidedShippingProviderName.isNullOrBlank()
        ) {
            throw badRequest(
                "Shipment cannot have both \"provider\" and \"userProvidedShippingProviderName\" fields set",
            )
        }
    }

    private fun applyShipmentUpdate(
        session: WriteSession,
        dbShipment: DbShippingShipment,
        shipmentUpdate: ShipmentTrackingDataUpdate,
        brandOwnerToken: Token<BRAND>,
    ): Boolean {
        val providerBefore = dbShipment.provider
        val brandProvidedNameBefore = dbShipment.brandProvidedShippingProviderName
        val isResolutionEnabled =
            settings.get(brandOwnerToken, ENABLE_BRAND_PROVIDED_CARRIER_PROVIDER_RESOLUTION_261129)
        if (!shipmentUpdate.provider.isNullOrBlank()) {
            dbShipment.provider = ShipmentCarrier.fromClientString(shipmentUpdate.provider)
            dbShipment.brandProvidedShippingProviderName = null
        } else if (!shipmentUpdate.userProvidedShippingProviderName.isNullOrBlank()) {
            dbShipment.provider = if (isResolutionEnabled) {
                BrandProvidedCarrierResolver.resolve(
                    shipmentType = dbShipment.shipmentType,
                    provider = null,
                    brandProvidedShippingProviderName = shipmentUpdate.userProvidedShippingProviderName,
                )
            } else {
                null
            }
            dbShipment.brandProvidedShippingProviderName = shipmentUpdate.userProvidedShippingProviderName
        }

        val trackingCodeChanged = !shipmentUpdate.trackingCode.isNullOrEmpty() &&
            shipmentUpdate.trackingCode?.trim() != dbShipment.trackingCode
        if (trackingCodeChanged) {
            dbShipment.updateTrackingCode(shipmentUpdate.trackingCode, clock.currentDateTime())
        }

        val carrierChanged = dbShipment.brandProvidedShippingProviderName != brandProvidedNameBefore ||
            (!shipmentUpdate.provider.isNullOrBlank() && dbShipment.provider != providerBefore)
        if (carrierChanged || trackingCodeChanged) {
            BrandProvidedTrackingCodeValidity.refresh(session, dbShipment, useEasyPostTracker = !carrierChanged)
        }

        session.update(dbShipment)
        return trackingCodeChanged
    }
}
