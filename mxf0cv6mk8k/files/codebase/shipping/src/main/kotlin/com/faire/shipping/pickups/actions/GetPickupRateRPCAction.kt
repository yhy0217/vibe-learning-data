package com.faire.shipping.pickups.actions

import com.faire.api.requireRequestNotNull
import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.common.TokenType
import com.faire.common.toCurrencyUnit
import com.faire.common.toToken
import com.faire.core.logging.DoNotLogRequest
import com.faire.core.logging.LogResponse
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.misk.authentication.BackendAccess
import com.faire.proto.data.UserRole.MAKER
import com.faire.shipments.pickups.PickupsTimeouts
import com.faire.shipments.pickups.ScheduledPickupService
import com.faire.shipping.authorization.ShippingOwnershipVerifier
import com.faire.shipping.proto.GetPickupRateRpcRequest
import com.faire.shipping.proto.GetPickupRateRpcResponse
import com.faire.shipping.proto.ShippingRPCServiceApisGetPickupRateBlockingServer
import com.faire.webserver.Deadline
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction
import java.util.concurrent.TimeUnit

@TagProductArea(ProductArea.SHIPPING)
@Singleton
internal class GetPickupRateRPCAction @Inject constructor(
    private val scheduledPickupService: ScheduledPickupService,
    private val shippingOwnershipVerifier: ShippingOwnershipVerifier,
) : WebAction, ShippingRPCServiceApisGetPickupRateBlockingServer {

    @BackendAccess
    @UserSession(allowedRoles = [MAKER])
    @RequiredCapabilities([CapabilityEnum.BUY_SHIPPING_RATE])
    @LogResponse
    @Deadline(PickupsTimeouts.PICKUPS_EXTERNAL_VENDOR_EXTENDED_TIMEOUT, TimeUnit.SECONDS)
    @DoNotLogRequest
    override fun GetPickupRate(
        request: GetPickupRateRpcRequest,
    ): GetPickupRateRpcResponse {
        val pickupAddress = requireRequestNotNull(request.pickupAddress) { "pickupAddress cannot be null" }
        val pickupCarrier = requireRequestNotNull(request.pickupCarrier) { "pickupCarrier cannot be null" }
        val pickupLocation = requireRequestNotNull(request.pickupLocation) { "pickupLocation cannot be null" }
        val brandCurrency = requireRequestNotNull(request.brandCurrency?.toCurrencyUnit()) { "brandCurrency cannot be null" }

        val brandToken = request.brandToken?.toToken<TokenType.BRAND>()
        if (brandToken != null) {
            shippingOwnershipVerifier.verifyBrandOwnership(brandToken)
        }

        val pickupRate = scheduledPickupService.getPickupRate(
            brandToken = brandToken,
            pickupAddress = pickupAddress,
            pickupCarrier = pickupCarrier,
            pickupCarrierService = request.pickupCarrierService,
            pickupLocation = pickupLocation,
            pickupWindow = request.pickupWindow,
            brandCurrency = brandCurrency,
        )

        return GetPickupRateRpcResponse(pickupRate = pickupRate)
    }
}
