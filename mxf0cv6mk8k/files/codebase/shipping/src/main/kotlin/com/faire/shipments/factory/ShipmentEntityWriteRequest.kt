package com.faire.shipments.factory

import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.proto.data.DutyPayer
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.Shipment
import com.faire.proto.data.ShipmentDataSourceEnum.ShipmentDataSource
import com.faire.proto.easypost.EasyPostShipment
import com.faire.proto.easypost.EasyPostTracker
import com.faire.proto.measurements.Measurements
import com.faire.shipments.ShipmentCarrier
import org.joda.money.CurrencyUnit
import org.joda.time.DateTime

data class ShipmentEntityWriteRequest(
    val provider: ShipmentCarrier?,
    val trackingCode: String?,
    val trackingCodeUpdatedAt: DateTime,
    val easyPostTracker: EasyPostTracker? = null,
    val isShipWithFaire: Boolean,
    val labelPurchasedBy: Shipment.LabelPurchasedBy,
    val fulfillmentMethod: Shipment.FulfillmentMethod,
    val palletCount: Int? = null,
    val shipmentType: Shipment.ShipmentType = Shipment.ShipmentType.PARCEL,
    val retailerCurrency: CurrencyUnit,
    val brandCurrency: CurrencyUnit,
    val brandOwnerToken: Token<BRAND>? = null,
    val retailerOwnerToken: Token<RETAILER>? = null,
    val originAddressToken: Token<ADDRESS>? = null,
    val destinationAddressToken: Token<ADDRESS>?,
    val brandProvidedShippingProviderName: String? = null,
    val deliveryEtaAt: DateTime? = null,
    val deliveredAt: DateTime? = null,
    val returnedAt: DateTime? = null,
    val inTransitAt: DateTime? = null,
    val inTransitDetectedAt: DateTime? = null,
    val handDelivered: Boolean = false,
    val pickupRequested: Boolean = false,
    val shippingLabelUrl: String? = null,
    val shippingLabelPrintingPreference: Shipment.ShippingLabelPrintingPreference? = null,
    val incoterm: EasyPostShipment.Options.Incoterms? = null,
    val deliveryConfirmation: EasyPostShipment.Options.DeliveryConfirmation? = null,
    val service: String? = null,
    val vendorReference: String? = null,
    val dutyPayer: DutyPayer? = null,
    val easyPostSourceShipment: EasyPostShipment? = null,
    val easyPostEstimatedRetailRateCents: Long? = null,
    val easyPostOriginalRetailRateCents: Long? = null,
    val easyPostOriginalListRateCents: Long? = null,
    val easyPostOriginalRateCents: Long? = null,
    val easyPostInflatedRateCents: Long? = null,
    val coveredCostShownToBrand: FaireMoney? = null,
    val reportedBrandCost: FaireMoney? = null,
    val packagingAndHandlingBrandCost: FaireMoney? = null,
    val faireBrandCost: FaireMoney? = null,
    val faireUsdCost: FaireMoney? = null,
    val measurements: Measurements? = null,
    val measurementsSource: ShipmentDataSource = ShipmentDataSource.FAIRE,
)
