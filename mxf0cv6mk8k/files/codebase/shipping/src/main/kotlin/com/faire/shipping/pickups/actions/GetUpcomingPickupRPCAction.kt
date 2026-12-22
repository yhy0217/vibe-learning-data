package com.faire.shipping.pickups.actions

import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.logging.LogRequest
import com.faire.core.logging.LogResponse
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.misk.authentication.BackendAccess
import com.faire.persistence.MigratingEntityRouter
import com.faire.proto.data.UserRole.MAKER
import com.faire.shipments.pickups.ScheduledPickupService
import com.faire.shipping.authorization.ShippingOwnershipVerifier
import com.faire.shipping.migrations.infra.ScheduledPickupShippingDbMigrationConfiguration
import com.faire.shipping.proto.GetUpcomingPickupRpcRequest
import com.faire.shipping.proto.GetUpcomingPickupRpcResponse
import com.faire.shipping.proto.ShippingRPCServiceApisGetUpcomingPickupBlockingServer
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction

@TagProductArea(ProductArea.SHIPPING)
@Singleton
internal class GetUpcomingPickupRPCAction @Inject constructor(
    private val scheduledPickupService: ScheduledPickupService,
    private val shippingOwnershipVerifier: ShippingOwnershipVerifier,
    private val migratingEntityRouter: MigratingEntityRouter,
) : WebAction, ShippingRPCServiceApisGetUpcomingPickupBlockingServer {

    @BackendAccess
    @UserSession(allowedRoles = [MAKER])
    @RequiredCapabilities([CapabilityEnum.BUY_SHIPPING_RATE])
    @LogResponse
    @LogRequest
    override fun GetUpcomingPickup(
        request: GetUpcomingPickupRpcRequest,
    ): GetUpcomingPickupRpcResponse {
        val brandToken = requireNotNull(request.brandToken) { "brandToken is required" }.toToken<BRAND>()
        migratingEntityRouter.route(ScheduledPickupShippingDbMigrationConfiguration, brandToken)
        val addressToken = requireNotNull(request.addressToken) { "addressToken is required" }
        val pickupCarrier = requireNotNull(request.pickupCarrier) { "pickupCarrier is required" }

        shippingOwnershipVerifier.verifyBrandOwnership(brandToken)

        val shipmentPickupInfo = scheduledPickupService.getUpcomingPickup(
            brandToken = brandToken,
            addressToken = addressToken.toToken(),
            pickupCarrier = pickupCarrier,
            pickupCarrierService = request.pickupCarrierService,
        )

        return GetUpcomingPickupRpcResponse(
            shipmentPickupInfo = shipmentPickupInfo,
        )
    }
}
