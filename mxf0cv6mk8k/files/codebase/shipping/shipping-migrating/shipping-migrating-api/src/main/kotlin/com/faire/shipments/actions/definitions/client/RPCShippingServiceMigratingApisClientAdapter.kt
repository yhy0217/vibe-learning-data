package com.faire.shipments.actions.definitions.client

import com.faire.core.http.safeExecute
import com.faire.settings.Settings
import com.faire.settings.ShipmentSetting.BUY_AND_CREATE_RETURN_SHIPMENTS_TIMEOUT_SECONDS
import com.faire.shipments.ShipmentEvent
import com.faire.shipping.proto.AdvanceShipmentsRpcRequest
import com.faire.shipping.proto.AdvanceShipmentsRpcResponse
import com.faire.shipping.proto.BuyAndCreateBuybackShipmentsRpcRequest
import com.faire.shipping.proto.BuyAndCreateBuybackShipmentsRpcResponse
import com.faire.shipping.proto.BuyAndCreateReturnShipmentsRpcRequest
import com.faire.shipping.proto.BuyAndCreateReturnShipmentsRpcResponse
import com.faire.shipping.proto.BuyShipmentInsuranceRpcRequest
import com.faire.shipping.proto.BuyShipmentInsuranceRpcResponse
import com.faire.shipping.proto.BuySwfRateRpcRequest
import com.faire.shipping.proto.BuySwfRateRpcResponse
import com.faire.shipping.proto.CancelPickupRpcRequest
import com.faire.shipping.proto.CancelPickupRpcResponse
import com.faire.shipping.proto.CancelReturnShipmentsRpcRequest
import com.faire.shipping.proto.CancelReturnShipmentsRpcResponse
import com.faire.shipping.proto.CancelShipmentsRpcRequest
import com.faire.shipping.proto.CancelShipmentsRpcResponse
import com.faire.shipping.proto.CreateOrUpdateDbShipmentTrackerRequest
import com.faire.shipping.proto.CreateOrUpdateDbShipmentTrackerResponse
import com.faire.shipping.proto.CreatePickupRpcRequest
import com.faire.shipping.proto.CreatePickupRpcResponse
import com.faire.shipping.proto.CreateShipmentsRpcRequest
import com.faire.shipping.proto.CreateShipmentsRpcResponse
import com.faire.shipping.proto.FinalizeShipmentCostsRpcRequest
import com.faire.shipping.proto.FinalizeShipmentCostsRpcResponse
import com.faire.shipping.proto.GetOrCreateScheduledPickupRpcRequest
import com.faire.shipping.proto.GetOrCreateScheduledPickupRpcResponse
import com.faire.shipping.proto.GetOrCreateShipmentTrackerRpcRequest
import com.faire.shipping.proto.GetOrCreateShipmentTrackerRpcResponse
import com.faire.shipping.proto.GetPickupAvailabilityRpcRequest
import com.faire.shipping.proto.GetPickupAvailabilityRpcResponse
import com.faire.shipping.proto.GetPickupRateRpcRequest
import com.faire.shipping.proto.GetPickupRateRpcResponse
import com.faire.shipping.proto.GetPickupScheduleOptionsRpcRequest
import com.faire.shipping.proto.GetPickupScheduleOptionsRpcResponse
import com.faire.shipping.proto.GetRetailerPalletPreferenceRpcRequest
import com.faire.shipping.proto.GetRetailerPalletPreferenceRpcResponse
import com.faire.shipping.proto.GetShipmentInsuranceRateRpcRequest
import com.faire.shipping.proto.GetShipmentInsuranceRateRpcResponse
import com.faire.shipping.proto.GetShipmentMeasurementsRpcRequest
import com.faire.shipping.proto.GetShipmentMeasurementsRpcResponse
import com.faire.shipping.proto.GetShipmentTrackerRpcRequest
import com.faire.shipping.proto.GetShipmentTrackerRpcResponse
import com.faire.shipping.proto.GetShippingEstimatesRequest
import com.faire.shipping.proto.GetShippingEstimatesRequestResponse
import com.faire.shipping.proto.GetSwfRatesForReportingRpcRequest
import com.faire.shipping.proto.GetSwfRatesForReportingRpcResponse
import com.faire.shipping.proto.GetSwfRatesRpcRequest
import com.faire.shipping.proto.GetSwfRatesRpcResponse
import com.faire.shipping.proto.GetUpcomingPickupRpcRequest
import com.faire.shipping.proto.GetUpcomingPickupRpcResponse
import com.faire.shipping.proto.ProcessReturnShipmentRpcRequest
import com.faire.shipping.proto.ProcessReturnShipmentRpcResponse
import com.faire.shipping.proto.ShippingRPCServiceApisClient
import com.faire.shipping.proto.TestingTrackingCodesRpcRequest
import com.faire.shipping.proto.TestingTrackingCodesRpcResponse
import com.faire.shipping.proto.UpdateEndShipperAddressRpcRequest
import com.faire.shipping.proto.UpdateEndShipperAddressRpcResponse
import com.faire.shipping.proto.UpdateShipmentTrackingRpcRequest
import com.faire.shipping.proto.UpdateShipmentTrackingRpcResponse
import com.faire.shipping.proto.UpdateShipmentsRpcRequest
import com.faire.shipping.proto.UpdateShipmentsRpcResponse
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Duration

@Singleton
class RPCShippingServiceMigratingApisClientAdapter @Inject internal constructor(
    private val shippingRPCServiceApisClient: ShippingRPCServiceApisClient,
    private val settings: Settings,
) : ShippingServiceMigratingApisClient {

    override fun getShipmentInsuranceRate(
        request: GetShipmentInsuranceRateRpcRequest,
    ): GetShipmentInsuranceRateRpcResponse {
        return shippingRPCServiceApisClient.GetShipmentInsuranceRate().safeExecute(request) { _, e -> throw e }
    }

    override fun buyShipmentInsurance(request: BuyShipmentInsuranceRpcRequest): BuyShipmentInsuranceRpcResponse {
        return shippingRPCServiceApisClient.BuyShipmentInsurance().safeExecute(request) { _, e -> throw e }
    }

    override fun getShipmentMeasurements(
        request: GetShipmentMeasurementsRpcRequest,
    ): GetShipmentMeasurementsRpcResponse {
        return shippingRPCServiceApisClient.GetShipmentMeasurements().safeExecute(request) { _, e -> throw e }
    }

    override fun getTrackerByTrackingId(request: GetShipmentTrackerRpcRequest): GetShipmentTrackerRpcResponse {
        return shippingRPCServiceApisClient.GetTrackerByTrackingId().safeExecute(request) { _, e -> throw e }
    }

    override fun getOrCreateTracker(
        request: GetOrCreateShipmentTrackerRpcRequest,
    ): GetOrCreateShipmentTrackerRpcResponse {
        return shippingRPCServiceApisClient.GetOrCreateTracker().safeExecute(request) { _, e -> throw e }
    }

    override fun testingTrackingCodes(request: TestingTrackingCodesRpcRequest): TestingTrackingCodesRpcResponse {
        return shippingRPCServiceApisClient.TestingTrackingCodes().safeExecute(request) { _, e -> throw e }
    }

    override fun createOrUpdateDbShipmentTracker(request: CreateOrUpdateDbShipmentTrackerRequest): CreateOrUpdateDbShipmentTrackerResponse {
        return shippingRPCServiceApisClient.CreateOrUpdateDbShipmentTracker().safeExecute(request) { _, e -> throw e }
    }

    override fun createShipments(request: CreateShipmentsRpcRequest): CreateShipmentsRpcResponse {
        return shippingRPCServiceApisClient
            .CreateShipments()
            .safeExecute(request) { _, e -> throw e }
    }

    override fun updateShipments(request: UpdateShipmentsRpcRequest): UpdateShipmentsRpcResponse {
        return shippingRPCServiceApisClient
            .UpdateShipments()
            .safeExecute(request) { _, e -> throw e }
    }

    override fun advanceShipments(request: AdvanceShipmentsRpcRequest): AdvanceShipmentsRpcResponse {
        return shippingRPCServiceApisClient
            .AdvanceShipments()
            .safeExecute(request) { _, e -> throw e }
    }

    override fun buyAndCreateReturnShipments(
        request: BuyAndCreateReturnShipmentsRpcRequest,
    ): BuyAndCreateReturnShipmentsRpcResponse {
        val timeout = Duration.ofSeconds(settings.get(BUY_AND_CREATE_RETURN_SHIPMENTS_TIMEOUT_SECONDS))
        return shippingRPCServiceApisClient
            .BuyAndCreateReturnShipments()
            .safeExecute(request, timeout = timeout) { _, e -> throw e }
    }

    override fun buyAndCreateBuybackShipments(
        request: BuyAndCreateBuybackShipmentsRpcRequest,
    ): BuyAndCreateBuybackShipmentsRpcResponse {
        return shippingRPCServiceApisClient
            .BuyAndCreateBuybackShipments()
            .safeExecute(request) { _, e -> throw e }
    }

    override fun getOrCreateScheduledPickup(request: GetOrCreateScheduledPickupRpcRequest): GetOrCreateScheduledPickupRpcResponse {
        return shippingRPCServiceApisClient.GetOrCreateScheduledPickup().safeExecute(request) { _, e -> throw e }
    }

    override fun getPickupRate(request: GetPickupRateRpcRequest): GetPickupRateRpcResponse {
        return shippingRPCServiceApisClient.GetPickupRate().safeExecute(request) { _, e -> throw e }
    }

    override fun getPickupScheduleOptions(request: GetPickupScheduleOptionsRpcRequest): GetPickupScheduleOptionsRpcResponse {
        return shippingRPCServiceApisClient.GetPickupScheduleOptions().safeExecute(request) { _, e -> throw e }
    }

    override fun getPickupAvailability(request: GetPickupAvailabilityRpcRequest): GetPickupAvailabilityRpcResponse {
        return shippingRPCServiceApisClient.GetPickupAvailability().safeExecute(request) { _, e -> throw e }
    }

    override fun getUpcomingPickup(request: GetUpcomingPickupRpcRequest): GetUpcomingPickupRpcResponse {
        return shippingRPCServiceApisClient.GetUpcomingPickup().safeExecute(request) { _, e -> throw e }
    }

    override fun createPickup(request: CreatePickupRpcRequest): CreatePickupRpcResponse {
        return shippingRPCServiceApisClient.CreatePickup().safeExecute(request) { _, e -> throw e }
    }

    override fun cancelPickup(request: CancelPickupRpcRequest): CancelPickupRpcResponse {
        return shippingRPCServiceApisClient.CancelPickup().safeExecute(request) { _, e -> throw e }
    }

    override fun cancelShipments(request: CancelShipmentsRpcRequest): CancelShipmentsRpcResponse {
        return shippingRPCServiceApisClient.CancelShipments().safeExecute(request) { _, e -> throw e }
    }

    override fun cancelReturnShipments(request: CancelReturnShipmentsRpcRequest): CancelReturnShipmentsRpcResponse {
        return shippingRPCServiceApisClient.CancelReturnShipments().safeExecute(request) { _, e -> throw e }
    }

    override fun processReturnShipment(
        request: ProcessReturnShipmentRpcRequest,
    ): ProcessReturnShipmentRpcResponse {
        return shippingRPCServiceApisClient.ProcessReturnShipment().safeExecute(request) { _, e -> throw e }
    }

    override fun getShippingEstimates(
        request: GetShippingEstimatesRequest,
        timeout: Duration?,
    ): GetShippingEstimatesRequestResponse {
        return shippingRPCServiceApisClient
            .GetShippingEstimates()
            .safeExecute(request, timeout = timeout) { _, e -> throw e }
    }

    override fun getSwfRates(request: GetSwfRatesRpcRequest): GetSwfRatesRpcResponse {
        return shippingRPCServiceApisClient.GetSwfRates().safeExecute(request) { _, e -> throw e }
    }

    override fun getSwfRatesUnfiltered(request: GetSwfRatesRpcRequest): GetSwfRatesRpcResponse {
        return shippingRPCServiceApisClient.GetSwfRatesUnfiltered().safeExecute(request) { _, e -> throw e }
    }

    override fun getSwfRatesForReporting(
        request: GetSwfRatesForReportingRpcRequest,
    ): GetSwfRatesForReportingRpcResponse {
        return shippingRPCServiceApisClient.GetSwfRatesForReporting().safeExecute(request) { _, e -> throw e }
    }

    override fun buySwfRate(request: BuySwfRateRpcRequest): BuySwfRateRpcResponse {
        return shippingRPCServiceApisClient.BuySwfRate().safeExecute(request) { _, e -> throw e }
    }

    override fun updateShipmentTracking(
        request: UpdateShipmentTrackingRpcRequest,
    ): List<ShipmentEvent> {
        return updateShipmentTrackingRpc(request)
            .shipmentEvents
            .map { it.toShipmentEvent() }
    }

    fun updateShipmentTrackingRpc(
        request: UpdateShipmentTrackingRpcRequest,
    ): UpdateShipmentTrackingRpcResponse {
        return shippingRPCServiceApisClient
            .UpdateShipmentTrackingBackendRequest()
            .safeExecute(request) { _, e -> throw e }
    }

    override fun finalizeShipmentCosts(
        request: FinalizeShipmentCostsRpcRequest,
    ): List<ShipmentEvent> {
        return finalizeShipmentCostsRpc(request)
            .shipmentEvents
            .map { it.toShipmentEvent() }
    }

    fun finalizeShipmentCostsRpc(
        request: FinalizeShipmentCostsRpcRequest,
    ): FinalizeShipmentCostsRpcResponse {
        return shippingRPCServiceApisClient
            .FinalizeShipmentCostsBackendRequest()
            .safeExecute(request) { _, e -> throw e }
    }

    override fun updateShipmentsFromTrackedData(request: UpdateShipmentsRpcRequest): Boolean {
        return updateShipments(request).shipmentsWithNewMeasurements.isNotEmpty()
    }

    override fun updateEndShipperAddress(
        request: UpdateEndShipperAddressRpcRequest,
    ): Unit = throw UnsupportedOperationException("Use updateEndShipperAddressRpc for direct RPC calls")

    fun updateEndShipperAddressRpc(
        request: UpdateEndShipperAddressRpcRequest,
    ): UpdateEndShipperAddressRpcResponse {
        return shippingRPCServiceApisClient.UpdateEndShipperAddress().safeExecute(request) { _, e -> throw e }
    }

    override fun getRetailerPalletPreference(
        request: GetRetailerPalletPreferenceRpcRequest,
    ): GetRetailerPalletPreferenceRpcResponse {
        return shippingRPCServiceApisClient.GetRetailerPalletPreference().safeExecute(request) { _, e -> throw e }
    }
}
