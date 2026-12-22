package com.faire.shipping.pickups.actions

import com.faire.api.ApiException.Companion.badRequest
import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.core.logging.LogRequest
import com.faire.core.logging.LogResponse
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.misk.authentication.BackendAccess
import com.faire.persistence.MigratingEntityRouter
import com.faire.proto.data.UserRole
import com.faire.shipments.ShipmentCarrier
import com.faire.shipments.pickups.ScheduledPickupService
import com.faire.shipping.authorization.ShippingOwnershipVerifier
import com.faire.shipping.migrations.infra.ScheduledPickupShippingDbMigrationConfiguration
import com.faire.shipping.proto.GetPickupAvailabilityRpcRequest
import com.faire.shipping.proto.GetPickupAvailabilityRpcResponse
import com.faire.shipping.proto.ShippingRPCServiceApisGetPickupAvailabilityBlockingServer
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction

@TagProductArea(ProductArea.SHIPPING)
@Singleton
internal class GetPickupAvailabilityRPCAction @Inject constructor(
    private val scheduledPickupService: ScheduledPickupService,
    private val ownershipVerifier: ShippingOwnershipVerifier,
    private val migratingEntityRouter: MigratingEntityRouter,
) : WebAction, ShippingRPCServiceApisGetPickupAvailabilityBlockingServer {

    @BackendAccess
    @LogResponse
    @UserSession(allowedRoles = [UserRole.RETAILER, UserRole.ADMIN, UserRole.RISK_OPS])
    @RequiredCapabilities([CapabilityEnum.BUY_SHIPPING_RATE])
    @LogRequest
    override fun GetPickupAvailability(
        request: GetPickupAvailabilityRpcRequest,
    ): GetPickupAvailabilityRpcResponse {
        val retailerToken = requireNotNull(request.retailerToken) { "retailerToken is required" }.toToken<RETAILER>()
        migratingEntityRouter.route(ScheduledPickupShippingDbMigrationConfiguration, retailerToken)
        val carrierString = requireNotNull(request.carrier) { "carrier is required" }
        val postalCode = requireNotNull(request.postalCode) { "postalCode is required" }

        ownershipVerifier.verifyRetailerOwnership(retailerToken, setOf(CapabilityEnum.BUY_SHIPPING_RATE))

        val carrier = ShipmentCarrier.carrierFromString(carrierString)
            ?: throw badRequest("Invalid carrier: $carrierString")

        val result = scheduledPickupService.getPickupAvailability(
            retailerToken = retailerToken,
            carrier = carrier,
            postalCode = postalCode,
        )

        return GetPickupAvailabilityRpcResponse(
            isPostalCodeSupported = result.isPostalCodeSupported,
            availablePickupDates = result.availablePickupDates,
            upcomingPickupDates = result.upcomingPickupDates,
        )
    }
}
