package com.faire.shipments.actions.definitions.client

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
import com.faire.shipping.proto.TestingTrackingCodesRpcRequest
import com.faire.shipping.proto.TestingTrackingCodesRpcResponse
import com.faire.shipping.proto.UpdateEndShipperAddressRpcRequest
import com.faire.shipping.proto.UpdateShipmentTrackingRpcRequest
import com.faire.shipping.proto.UpdateShipmentsRpcRequest
import com.faire.shipping.proto.UpdateShipmentsRpcResponse
import java.time.Duration

interface ShippingServiceMigratingApisClient {

    fun getShippingEstimates(
        request: GetShippingEstimatesRequest,
        timeout: Duration? = null,
    ): GetShippingEstimatesRequestResponse

    fun getSwfRates(request: GetSwfRatesRpcRequest): GetSwfRatesRpcResponse

    fun getSwfRatesUnfiltered(request: GetSwfRatesRpcRequest): GetSwfRatesRpcResponse

    fun getSwfRatesForReporting(
        request: GetSwfRatesForReportingRpcRequest,
    ): GetSwfRatesForReportingRpcResponse

    fun buySwfRate(request: BuySwfRateRpcRequest): BuySwfRateRpcResponse

    fun getShipmentInsuranceRate(request: GetShipmentInsuranceRateRpcRequest): GetShipmentInsuranceRateRpcResponse

    fun getShipmentMeasurements(request: GetShipmentMeasurementsRpcRequest): GetShipmentMeasurementsRpcResponse

    fun buyShipmentInsurance(request: BuyShipmentInsuranceRpcRequest): BuyShipmentInsuranceRpcResponse

    fun getTrackerByTrackingId(request: GetShipmentTrackerRpcRequest): GetShipmentTrackerRpcResponse

    fun getOrCreateTracker(request: GetOrCreateShipmentTrackerRpcRequest): GetOrCreateShipmentTrackerRpcResponse

    fun testingTrackingCodes(request: TestingTrackingCodesRpcRequest): TestingTrackingCodesRpcResponse

    fun createOrUpdateDbShipmentTracker(request: CreateOrUpdateDbShipmentTrackerRequest): CreateOrUpdateDbShipmentTrackerResponse

    fun createShipments(request: CreateShipmentsRpcRequest): CreateShipmentsRpcResponse

    fun updateShipments(request: UpdateShipmentsRpcRequest): UpdateShipmentsRpcResponse

    fun advanceShipments(request: AdvanceShipmentsRpcRequest): AdvanceShipmentsRpcResponse

    fun buyAndCreateReturnShipments(
        request: BuyAndCreateReturnShipmentsRpcRequest,
    ): BuyAndCreateReturnShipmentsRpcResponse

    fun buyAndCreateBuybackShipments(
        request: BuyAndCreateBuybackShipmentsRpcRequest,
    ): BuyAndCreateBuybackShipmentsRpcResponse

    fun getOrCreateScheduledPickup(request: GetOrCreateScheduledPickupRpcRequest): GetOrCreateScheduledPickupRpcResponse

    fun getPickupRate(request: GetPickupRateRpcRequest): GetPickupRateRpcResponse

    fun getPickupScheduleOptions(request: GetPickupScheduleOptionsRpcRequest): GetPickupScheduleOptionsRpcResponse

    fun getPickupAvailability(request: GetPickupAvailabilityRpcRequest): GetPickupAvailabilityRpcResponse

    fun getUpcomingPickup(request: GetUpcomingPickupRpcRequest): GetUpcomingPickupRpcResponse

    fun createPickup(request: CreatePickupRpcRequest): CreatePickupRpcResponse

    fun cancelPickup(request: CancelPickupRpcRequest): CancelPickupRpcResponse

    fun cancelShipments(request: CancelShipmentsRpcRequest): CancelShipmentsRpcResponse

    fun cancelReturnShipments(request: CancelReturnShipmentsRpcRequest): CancelReturnShipmentsRpcResponse

    fun processReturnShipment(request: ProcessReturnShipmentRpcRequest): ProcessReturnShipmentRpcResponse

    fun updateShipmentTracking(request: UpdateShipmentTrackingRpcRequest): List<ShipmentEvent>

    fun finalizeShipmentCosts(
        request: FinalizeShipmentCostsRpcRequest,
    ): List<ShipmentEvent>

    fun updateShipmentsFromTrackedData(request: UpdateShipmentsRpcRequest): Boolean

    fun updateEndShipperAddress(request: UpdateEndShipperAddressRpcRequest)

    fun getRetailerPalletPreference(
        request: GetRetailerPalletPreferenceRpcRequest,
    ): GetRetailerPalletPreferenceRpcResponse
}
