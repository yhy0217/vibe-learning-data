package com.faire.shipping.pickups.actions

import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.common.TokenType.BRAND
import com.faire.common.toCurrencyUnit
import com.faire.common.toToken
import com.faire.core.logging.DoNotLogRequest
import com.faire.core.logging.LogResponse
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.misk.authentication.BackendAccess
import com.faire.persistence.MigratingEntityRouter
import com.faire.proto.data.UserRole.MAKER
import com.faire.shipments.pickups.PickupsTimeouts
import com.faire.shipments.pickups.ScheduledPickupService
import com.faire.shipping.authorization.ShippingOwnershipVerifier
import com.faire.shipping.migrations.infra.ScheduledPickupShippingDbMigrationConfiguration
import com.faire.shipping.proto.CreatePickupRpcRequest
import com.faire.shipping.proto.CreatePickupRpcResponse
import com.faire.shipping.proto.ShippingRPCServiceApisCreatePickupBlockingServer
import com.faire.webserver.Deadline
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction
import java.util.concurrent.TimeUnit

@TagProductArea(ProductArea.SHIPPING)
@Singleton
internal class CreatePickupRPCAction @Inject constructor(
    private val scheduledPickupService: ScheduledPickupService,
    private val shippingOwnershipVerifier: ShippingOwnershipVerifier,
    private val pickupShipmentOwnershipVerifier: PickupShipmentOwnershipVerifier,
    private val migratingEntityRouter: MigratingEntityRouter,
    private val scheduledPickupEventJsonBuilder: ScheduledPickupEventJsonBuilder,
) : WebAction, ShippingRPCServiceApisCreatePickupBlockingServer {

    @BackendAccess
    @UserSession(allowedRoles = [MAKER])
    @RequiredCapabilities([CapabilityEnum.BUY_SHIPPING_RATE])
    @LogResponse
    @Deadline(PickupsTimeouts.PICKUPS_EXTERNAL_VENDOR_EXTENDED_TIMEOUT, TimeUnit.SECONDS)
    @DoNotLogRequest
    override fun CreatePickup(
        request: CreatePickupRpcRequest,
    ): CreatePickupRpcResponse {
        val brandOrderToken = requireNotNull(request.brandOrderToken)
        val brandToken = requireNotNull(request.brandToken).toToken<BRAND>()
        migratingEntityRouter.route(ScheduledPickupShippingDbMigrationConfiguration, brandToken)
        val pickupAddress = requireNotNull(request.pickupAddress)
        val pickupCarrier = requireNotNull(request.pickupCarrier)
        val pickupLocation = requireNotNull(request.pickupLocation)
        val pickupWindow = requireNotNull(request.pickupWindow)
        val brandCurrency = requireNotNull(request.brandCurrency?.toCurrencyUnit())

        shippingOwnershipVerifier.verifyOrderOwnership(brandOrderToken.toToken())
        shippingOwnershipVerifier.verifyBrandOwnership(brandToken)
        pickupShipmentOwnershipVerifier.verifyShipmentsOwnership(
            shipmentTokens = request.shipmentTokens.map { it.toToken() },
            brandToken = brandToken,
        )

        val pickupInfo = scheduledPickupService.createPickup(
            brandOrderToken = brandOrderToken.toToken(),
            brandToken = brandToken,
            shipmentTokens = request.shipmentTokens.map { it.toToken() },
            pickupAddress = pickupAddress,
            pickupCarrier = pickupCarrier,
            pickupLocation = pickupLocation,
            pickupWindow = pickupWindow,
            pickupItems = request.pickupItems,
            pickupCustomerInfo = request.pickupCustomerInfo,
            customsValue = request.customsValue,
            brandCurrency = brandCurrency,
        )
        return CreatePickupRpcResponse(
            pickupInfo = pickupInfo,
            scheduledPickupEventJson = scheduledPickupEventJsonBuilder.build(pickupInfo.scheduledPickupToken?.toToken()),
        )
    }
}
