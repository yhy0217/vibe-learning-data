package com.faire.shipping.pickups.actions

import com.faire.api.requireRequestNotNull
import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.common.TokenType
import com.faire.common.toToken
import com.faire.core.common.OperationalDoc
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
import com.faire.shipping.proto.GetPickupScheduleOptionsRpcRequest
import com.faire.shipping.proto.GetPickupScheduleOptionsRpcResponse
import com.faire.shipping.proto.ShippingRPCServiceApisGetPickupScheduleOptionsBlockingServer
import com.faire.validation.annotations.EnableInputValidation
import com.faire.webserver.Deadline
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction
import java.util.concurrent.TimeUnit

@TagProductArea(ProductArea.SHIPPING)
@Singleton
internal class GetPickupScheduleOptionsRPCAction @Inject constructor(
    private val scheduledPickupService: ScheduledPickupService,
    private val shippingOwnershipVerifier: ShippingOwnershipVerifier,
) : WebAction, ShippingRPCServiceApisGetPickupScheduleOptionsBlockingServer {

    @OperationalDoc(
        purpose = """
        Fetches the pickup dates and times the carrier offers for a brand's pickup address, shown in the brand portal
        pickup scheduling form.
        """,
        failureImpact = """
            No blocking user impact on failure. The brand portal falls back to its default pickup date rules, so the
            brand may pick a date the carrier cannot serve and see the carrier's error when scheduling.
        """,
    )
    @BackendAccess
    @EnableInputValidation
    @UserSession(allowedRoles = [MAKER])
    @RequiredCapabilities([CapabilityEnum.BUY_SHIPPING_RATE])
    @LogResponse
    @Deadline(PickupsTimeouts.PICKUPS_EXTERNAL_VENDOR_EXTENDED_TIMEOUT, TimeUnit.SECONDS)
    @DoNotLogRequest
    override fun GetPickupScheduleOptions(
        request: GetPickupScheduleOptionsRpcRequest,
    ): GetPickupScheduleOptionsRpcResponse {
        val pickupAddress = requireRequestNotNull(request.pickupAddress) { "pickupAddress cannot be null" }
        val pickupCarrier = requireRequestNotNull(request.pickupCarrier) { "pickupCarrier cannot be null" }

        val brandToken = requireRequestNotNull(request.brandToken) { "brandToken cannot be null" }
            .toToken<TokenType.BRAND>()
        shippingOwnershipVerifier.verifyBrandOwnership(brandToken)

        val scheduleOptions = scheduledPickupService.getPickupScheduleOptions(
            pickupAddress = pickupAddress,
            pickupCarrier = pickupCarrier,
            pickupCarrierService = request.pickupCarrierService,
            destinationCountryCode = request.destinationCountryCode,
            dispatchDates = request.dispatchDates,
        )

        return GetPickupScheduleOptionsRpcResponse(scheduleOptions = scheduleOptions)
    }
}
