package com.faire.shipping.pickups.actions

import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.common.TokenType.RETAILER
import com.faire.common.toDateTime
import com.faire.common.toToken
import com.faire.core.logging.DoNotLogRequest
import com.faire.core.logging.LogResponse
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.misk.authentication.BackendAccess
import com.faire.persistence.MigratingEntityRouter
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.data.UserRole
import com.faire.proto.data.UserRole.MAKER
import com.faire.shipments.pickups.ScheduledPickupService
import com.faire.shipping.authorization.ShippingOwnershipVerifier
import com.faire.shipping.migrations.infra.ScheduledPickupShippingDbMigrationConfiguration
import com.faire.shipping.proto.GetOrCreateScheduledPickupRpcRequest
import com.faire.shipping.proto.GetOrCreateScheduledPickupRpcResponse
import com.faire.shipping.proto.ShippingRPCServiceApisGetOrCreateScheduledPickupBlockingServer
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction

@TagProductArea(ProductArea.SHIPPING)
@Singleton
internal class GetOrCreateScheduledPickupRPCAction @Inject constructor(
    private val scheduledPickupService: ScheduledPickupService,
    private val shippingOwnershipVerifier: ShippingOwnershipVerifier,
    private val migratingEntityRouter: MigratingEntityRouter,
    private val scheduledPickupEventJsonBuilder: ScheduledPickupEventJsonBuilder,
) : WebAction, ShippingRPCServiceApisGetOrCreateScheduledPickupBlockingServer {

    @BackendAccess
    @UserSession(allowedRoles = [MAKER, UserRole.RETAILER, UserRole.ADMIN])
    @RequiredCapabilities([CapabilityEnum.PROCESS_RETURNS])
    @LogResponse
    @DoNotLogRequest
    @EndpointPriority(Priority.CRITICAL)
    override fun GetOrCreateScheduledPickup(
        request: GetOrCreateScheduledPickupRpcRequest,
    ): GetOrCreateScheduledPickupRpcResponse {
        val retailerToken = requireNotNull(request.retailerToken) { "retailerToken is required" }.toToken<RETAILER>()
        migratingEntityRouter.route(ScheduledPickupShippingDbMigrationConfiguration, retailerToken)
        val senderAddressToken = requireNotNull(request.senderAddressToken) { "senderAddressToken is required" }
        val easyPostSenderAddress = requireNotNull(request.easyPostSenderAddress) { "easyPostSenderAddress is required" }
        val earliestLocalPickupAt = requireNotNull(request.earliestLocalPickupAt) { "earliestLocalPickupAt is required" }
        val latestLocalPickupAt = requireNotNull(request.latestLocalPickupAt) { "latestLocalPickupAt is required" }

        shippingOwnershipVerifier.verifyRetailerOwnership(retailerToken, setOf(CapabilityEnum.PROCESS_RETURNS))

        val scheduledPickup = scheduledPickupService.getOrCreateScheduledPickup(
            retailerToken = retailerToken,
            shipmentToken = request.shipmentToken?.toToken(),
            easyPostSenderAddress = easyPostSenderAddress,
            senderAddressToken = senderAddressToken.toToken(),
            earliestLocalPickupAt = earliestLocalPickupAt,
            latestLocalPickupAt = latestLocalPickupAt,
            earliestPickupAt = request.earliestPickupAtMillis?.toDateTime(),
            latestPickupAt = request.latestPickupAtMillis?.toDateTime(),
        )

        return GetOrCreateScheduledPickupRpcResponse(
            scheduledPickup = scheduledPickup,
            scheduledPickupEventJson = scheduledPickupEventJsonBuilder.build(scheduledPickup.token?.toToken()),
        )
    }
}
