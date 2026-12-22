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
import com.faire.shipping.proto.CancelPickupRpcRequest
import com.faire.shipping.proto.CancelPickupRpcResponse
import com.faire.shipping.proto.ShippingRPCServiceApisCancelPickupBlockingServer
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction

@TagProductArea(ProductArea.SHIPPING)
@Singleton
internal class CancelPickupRPCAction @Inject constructor(
    private val scheduledPickupService: ScheduledPickupService,
    private val shippingOwnershipVerifier: ShippingOwnershipVerifier,
    private val pickupShipmentOwnershipVerifier: PickupShipmentOwnershipVerifier,
    private val scheduledPickupOwnershipVerifier: ScheduledPickupOwnershipVerifier,
    private val migratingEntityRouter: MigratingEntityRouter,
    private val scheduledPickupEventJsonBuilder: ScheduledPickupEventJsonBuilder,
) : WebAction, ShippingRPCServiceApisCancelPickupBlockingServer {

    @BackendAccess
    @UserSession(allowedRoles = [MAKER])
    @RequiredCapabilities([CapabilityEnum.BUY_SHIPPING_RATE])
    @LogResponse
    @LogRequest
    override fun CancelPickup(
        request: CancelPickupRpcRequest,
    ): CancelPickupRpcResponse {
        val brandOrderToken = requireNotNull(request.brandOrderToken)
        val brandToken = requireNotNull(request.brandToken).toToken<BRAND>()
        migratingEntityRouter.route(ScheduledPickupShippingDbMigrationConfiguration, brandToken)
        val shipmentTokens = request.shipmentTokens
        val scheduledPickupToken = requireNotNull(request.scheduledPickupToken)
        val shouldCancelEntirePickup = requireNotNull(request.shouldCancelEntirePickup)

        shippingOwnershipVerifier.verifyOrderOwnership(brandOrderToken.toToken())
        shippingOwnershipVerifier.verifyBrandOwnership(brandToken)
        pickupShipmentOwnershipVerifier.verifyShipmentsOwnership(shipmentTokens.map { it.toToken() }, brandToken)
        scheduledPickupOwnershipVerifier.verifyScheduledPickupOwnership(scheduledPickupToken.toToken(), brandToken)

        val isSuccess = scheduledPickupService.cancelPickup(
            brandOrderToken = brandOrderToken.toToken(),
            brandToken = brandToken,
            shipmentTokens = shipmentTokens.map { it.toToken() },
            scheduledPickupToken = scheduledPickupToken.toToken(),
            shouldCancelEntirePickup = shouldCancelEntirePickup,
        )

        return CancelPickupRpcResponse(
            isSuccess = isSuccess,
            scheduledPickupEventJson = scheduledPickupEventJsonBuilder.build(scheduledPickupToken.toToken()),
        )
    }
}
