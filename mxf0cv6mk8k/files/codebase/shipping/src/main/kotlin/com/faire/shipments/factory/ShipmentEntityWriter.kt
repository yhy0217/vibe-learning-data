package com.faire.shipments.factory

import com.faire.common.DateTimes
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.SHIPMENT
import com.faire.common.toCurrencyUnit
import com.faire.common.toToken
import com.faire.core.cache.WireAdapter
import com.faire.core.env.Env
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.toDimension
import com.faire.core.protos.toWeight
import com.faire.core.time.Clock
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.proto.data.Shipment
import com.faire.proto.data.ShipmentDataSourceEnum.ShipmentDataSource
import com.faire.proto.measurements.Measurements
import com.faire.settings.Settings
import com.faire.settings.ShippingShipmentSetting.ENABLE_BRAND_PROVIDED_CARRIER_PROVIDER_RESOLUTION_261129
import com.faire.shipments.ShipmentCarrier
import com.faire.shipments.ShipmentEvent
import com.faire.shipments.hasFinalizedCosts
import com.faire.shipments.jobs.UpdateOrderShipmentJob
import com.faire.shipments.jobs.trackerRefreshDelayHours
import com.faire.shipments.physical_measurements.ShippingPhysicalMeasurementsWriter
import com.faire.shipments.service.CarrierMeasurementsHelper
import com.faire.shipments.shipment_updates.ShipmentAdvancer
import com.faire.shipping.persistence.entities.DbEasyPostShipment
import com.faire.shipping.persistence.entities.DbShippingShipment
import com.faire.shipping.persistence.queries.ShippingShipmentQueries
import com.faire.shipping.proto.ShipmentToUpdate
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.SHIPPING)

@Singleton
internal class ShipmentEntityWriter @Inject constructor(
    private val dbShippingShipmentFactory: DbShippingShipment.Factory,
    private val easyPostShipmentFactory: DbEasyPostShipment.Factory,
    private val physicalMeasurementsWriter: ShippingPhysicalMeasurementsWriter,
    private val wireAdapter: WireAdapter,
    private val jobPublisher: JobPublisher,
    private val clock: Clock,
    private val shipmentAdvancer: ShipmentAdvancer,
    @CrdbDefaultCustom private val transactor: Transactor,
    private val env: Env,
    private val settings: Settings,
) {
    fun createShipment(session: WriteSession, request: ShipmentEntityWriteRequest): ShipmentEvent {
        val dbEasyPostShipment = request.easyPostSourceShipment
            ?.takeIf { it.id != null }
            ?.let { easyPostShipmentFactory.createOrUpdate(session, it) }

        val dbShipment = dbShippingShipmentFactory.create(
            session = session,
            dbBrandCurrency = request.brandCurrency,
            retailerCurrency = request.retailerCurrency,
            trackingCode = request.trackingCode,
            trackingCodeUpdatedAt = request.trackingCodeUpdatedAt,
            provider = if (isProviderResolutionEnabled(request.brandOwnerToken)) {
                BrandProvidedCarrierResolver.resolve(
                    shipmentType = request.shipmentType,
                    provider = request.provider,
                    brandProvidedShippingProviderName = request.brandProvidedShippingProviderName,
                )
            } else {
                request.provider
            },
            service = request.service,
            easyPostTracker = request.easyPostTracker,
            isShipWithFaire = request.isShipWithFaire,
            fulfillmentMethod = request.fulfillmentMethod,
            palletCount = request.palletCount,
            shipmentType = request.shipmentType,
            labelPurchasedBy = request.labelPurchasedBy,
            brandOwnerToken = request.brandOwnerToken,
            retailerOwnerToken = request.retailerOwnerToken,
            originAddressToken = request.originAddressToken,
            destinationAddressToken = request.destinationAddressToken,
            brandProvidedShippingProviderName = request.brandProvidedShippingProviderName,
            deliveryEtaAt = request.deliveryEtaAt,
            inTransitAt = request.inTransitAt,
            inTransitDetectedAt = request.inTransitDetectedAt,
            deliveredAt = request.deliveredAt,
            returnedAt = request.returnedAt,
            handDelivered = request.handDelivered,
            pickupRequested = request.pickupRequested,
            shippingLabelUrl = request.shippingLabelUrl,
            shippingLabelPrintingPreference = request.shippingLabelPrintingPreference,
            incoterm = request.incoterm,
            deliveryConfirmation = request.deliveryConfirmation,
            easyPostShipment = dbEasyPostShipment,
            easyPostOriginalRetailRateCents = request.easyPostOriginalRetailRateCents,
            easyPostOriginalListRateCents = request.easyPostOriginalListRateCents,
            easyPostOriginalRateCents = request.easyPostOriginalRateCents,
            easyPostInflatedRateCents = request.easyPostInflatedRateCents,
            vendorReference = request.vendorReference,
            dutyPayer = request.dutyPayer,
        )

        if (request.measurements != null) {
            physicalMeasurementsWriter.create(
                session = session,
                measurements = request.measurements,
                dbShipment = dbShipment,
                source = request.measurementsSource,
            )
        }

        dbShipment.setCost(
            coveredCostShownToBrand = request.coveredCostShownToBrand,
            reportedBrandCost = request.reportedBrandCost,
            packagingAndHandlingBrandCost = request.packagingAndHandlingBrandCost,
        )
        if (request.faireBrandCost != null && request.faireUsdCost != null) {
            dbShipment.setFaireCost(
                faireBrandCost = request.faireBrandCost,
                faireUsdCost = request.faireUsdCost,
            )
        }
        // Must run after setFaireCost: faireCostCents has a side-effect setter that also writes
        // easyPostEstimatedRetailRateCents, and we want the EasyPost list_rate to win.
        if (request.easyPostEstimatedRetailRateCents != null) {
            dbShipment.easyPostEstimatedRetailRateCents = request.easyPostEstimatedRetailRateCents
        }
        BrandProvidedTrackingCodeValidity.refresh(session, dbShipment)
        session.update(dbShipment)

        session.flush()
        return dbShipment.getEvent(wireAdapter)
    }

    /**
     * Applies all DbShipment writes for the cost-finalization flow. Sets cost values and
     * advances shipment state.
     */
    fun finalizeShipmentEntityCost(
        request: ShipmentCostFinalizationRequest,
    ): List<ShipmentEvent> {
        logger.info(
            message = "Finalizing brand order shipment costs",
            metadata = mapOf(
                "metadata" to mapOf(
                    "brandOrderToken" to request.brandOrderToken,
                    "shipmentTokens" to request.shipmentTokens,
                ),
            ),
        )

        return transactor.callPrimary { session ->
            // Faire cost writes (3PB only). Empty map for AUTO_REIMB.
            for ((shipmentToken, costs) in request.faireCostsByShipmentToken) {
                val dbShipment = loadShipment(session, shipmentToken)
                dbShipment.setFaireCost(
                    faireBrandCost = costs.faireCostInBrandCurrency,
                    faireUsdCost = costs.faireCostInUsd,
                )
                session.update(dbShipment)
            }

            for (shipmentToken in request.shipmentTokens) {
                val dbShipment = loadShipment(session, shipmentToken)
                if (dbShipment.hasFinalizedCosts()) continue
                shipmentAdvancer.advanceToCostsFinalized(session, dbShipment)
                val deliveredAt = dbShipment.deliveredAt
                if (deliveredAt != null) {
                    shipmentAdvancer.advanceToDelivered(session, dbShipment, deliveredAt)
                }
            }

            request.shipmentUpdates.map { updateShipment(session, it).event }
        }
    }

    fun updateShipment(session: WriteSession, request: ShipmentToUpdate): ShipmentUpdateResult {
        val shipmentToken = checkNotNull(request.shipmentToken) { "shipmentToken is required" }.toToken<SHIPMENT>()
        val dbShipment = loadShipment(session, shipmentToken)

        val costUpdate = request.costUpdate
        if (costUpdate != null) {
            dbShipment.setCost(
                coveredCostShownToBrand = costUpdate.coveredCostShownToBrand,
                reportedBrandCost = costUpdate.reportedBrandCost,
                packagingAndHandlingBrandCost = costUpdate.packagingAndHandlingBrandCost,
            )
        }

        val trackingCodeBefore = dbShipment.trackingCode
        val providerBefore = dbShipment.provider
        val brandProvidedNameBefore = dbShipment.brandProvidedShippingProviderName
        applyShipmentInformation(session, dbShipment, request)
        val wroteNewMeasurements = applyMeasurements(session, dbShipment, request)
        val carrierChanged = dbShipment.brandProvidedShippingProviderName != brandProvidedNameBefore ||
            (!request.provider.isNullOrEmpty() && dbShipment.provider != providerBefore)
        if (carrierChanged || dbShipment.trackingCode != trackingCodeBefore) {
            BrandProvidedTrackingCodeValidity.refresh(session, dbShipment, useEasyPostTracker = !carrierChanged)
        }
        session.update(dbShipment)
        advanceShipmentState(session, dbShipment, request)

        return ShipmentUpdateResult(
            event = dbShipment.getEvent(wireAdapter),
            wroteNewMeasurements = wroteNewMeasurements,
        )
    }

    private fun publishTrackingRefresh(shipmentToken: Token<SHIPMENT>, delayHours: Int) {
        val job = UpdateOrderShipmentJob(listOf(shipmentToken))
        if (delayHours > 0) {
            jobPublisher.delayedPublish(job, clock.currentDateTime().plusHours(delayHours))
        } else {
            jobPublisher.publish(job)
        }
    }

    private fun isProviderResolutionEnabled(brandToken: Token<BRAND>?): Boolean {
        return brandToken != null && settings.get(brandToken, ENABLE_BRAND_PROVIDED_CARRIER_PROVIDER_RESOLUTION_261129)
    }

    private fun loadShipment(session: WriteSession, token: Token<SHIPMENT>): DbShippingShipment =
        ShippingShipmentQueries.findByToken(session, token)

    private fun applyShipmentInformation(
        session: WriteSession,
        dbShipment: DbShippingShipment,
        request: ShipmentToUpdate,
    ) {
        if (!request.provider.isNullOrEmpty()) {
            dbShipment.provider = ShipmentCarrier.fromClientString(request.provider)
            dbShipment.brandProvidedShippingProviderName = null
        } else if (!request.brandProvidedShippingProviderName.isNullOrEmpty()) {
            val requestedShipmentType = request.shipmentType
                ?.takeIf { it != Shipment.ShipmentType.SHIPMENT_TYPE_UNKNOWN }
                ?: dbShipment.shipmentType
            dbShipment.provider = if (isProviderResolutionEnabled(dbShipment.brandOwnerToken())) {
                BrandProvidedCarrierResolver.resolve(
                    shipmentType = requestedShipmentType,
                    provider = null,
                    brandProvidedShippingProviderName = request.brandProvidedShippingProviderName,
                )
            } else {
                null
            }
            dbShipment.brandProvidedShippingProviderName = request.brandProvidedShippingProviderName
        }

        if (!request.trackingCode.isNullOrEmpty() &&
            request.trackingCode?.trim { it <= ' ' } != dbShipment.trackingCode
        ) {
            dbShipment.updateTrackingCode(request.trackingCode, clock.currentDateTime())

            // Queues a tracker-refresh job so EasyPost can correctly select the shipment provider
            // if missing or wrong. Published per-shipment — each future RPC call owns its own job.
            publishTrackingRefresh(
                shipmentToken = dbShipment.token,
                delayHours = dbShipment.fulfillmentMethod.trackerRefreshDelayHours(env, dbShipment.trackingCode),
            )
        }
        val easyPostSourceShipment = request.easyPostSourceShipment
        if (easyPostSourceShipment != null && !easyPostSourceShipment.id.isNullOrEmpty()) {
            dbShipment.easyPostShipment = easyPostShipmentFactory.createOrUpdate(session, easyPostSourceShipment)
        }
        if (!request.shippingLabelUrl.isNullOrEmpty()) {
            dbShipment.shippingLabelUrl = request.shippingLabelUrl
        }

        if (request.deliveryEtaAt != null) {
            dbShipment.deliveryEtaAt = DateTimes.fromMillis(request.deliveryEtaAt!!)
        }
        if (request.returnedAt != null) {
            dbShipment.returnedAt = DateTimes.fromMillis(request.returnedAt!!)
        }
        if (request.shippingLabelPrintingPreference != null) {
            dbShipment.shippingLabelPrintingPreference = request.shippingLabelPrintingPreference
        }

        applyService(session, dbShipment, request.service)

        val trackingCodeHasAssociatedShipments = request.trackingCodeHasAssociatedShipments
        if (trackingCodeHasAssociatedShipments != null &&
            dbShipment.trackingCodeHasAssociatedShipments != trackingCodeHasAssociatedShipments
        ) {
            dbShipment.trackingCodeHasAssociatedShipments = trackingCodeHasAssociatedShipments
        }

        val retailerCurrency = request.retailerCurrency
        if (!retailerCurrency.isNullOrEmpty()) {
            dbShipment.updateRetailerCurrency(
                checkNotNull(retailerCurrency.toCurrencyUnit()) { "Invalid retailerCurrency: $retailerCurrency" },
            )
        }

        if (request.palletCount != null) {
            dbShipment.palletCount = request.palletCount
        }

        val shipmentType = request.shipmentType
        if (shipmentType != null && shipmentType != Shipment.ShipmentType.SHIPMENT_TYPE_UNKNOWN) {
            dbShipment.shipmentType = shipmentType
        }
    }

    private fun applyMeasurements(
        session: WriteSession,
        dbShipment: DbShippingShipment,
        request: ShipmentToUpdate,
    ): Boolean {
        val requested = request.measurements ?: return false
        val existing = dbShipment.physicalMeasurements?.toWire(wireAdapter)
        val newMeasurements = Measurements(
            weight = requested.weight ?: existing?.weight,
            massUnit = requested.massUnit ?: existing?.massUnit,
            length = requested.length ?: existing?.length,
            width = requested.width ?: existing?.width,
            height = requested.height ?: existing?.height,
            distanceUnit = requested.distanceUnit ?: existing?.distanceUnit,
        )
        return maybeUpdateShipmentPhysicalMeasurements(
            session = session,
            dbShipment = dbShipment,
            existing = existing,
            newMeasurements = newMeasurements,
            source = request.measurementsSource ?: ShipmentDataSource.FAIRE,
        )
    }

    private fun applyService(session: WriteSession, dbShipment: DbShippingShipment, service: String?) {
        if (service == null) return
        when {
            dbShipment.service == null -> {
                dbShipment.service = service
                logger.info(
                    message = "Updating shipment service",
                    metadata = mapOf(
                        "shipmentToken" to dbShipment.token,
                        "service" to service,
                    ),
                )
            }
            dbShipment.service != service -> {
                logger.warn(
                    message = "Existing service mismatches request service",
                    metadata = mapOf(
                        "shipmentToken" to dbShipment.token,
                        "existingService" to dbShipment.service!!,
                        "service" to service,
                    ),
                )
            }
            else -> Unit
        }
    }

    private fun advanceShipmentState(session: WriteSession, dbShipment: DbShippingShipment, request: ShipmentToUpdate) {
        val inTransitAt = request.inTransitAt
        if (inTransitAt != null) {
            shipmentAdvancer.advanceToInTransit(session, dbShipment, DateTimes.fromMillis(inTransitAt))
        }
        val deliveredAt = request.deliveredAt
        if (deliveredAt != null) {
            shipmentAdvancer.advanceToDelivered(session, dbShipment, DateTimes.fromMillis(deliveredAt))
        }
    }

    private fun maybeUpdateShipmentPhysicalMeasurements(
        session: WriteSession,
        dbShipment: DbShippingShipment,
        existing: Measurements?,
        newMeasurements: Measurements,
        source: ShipmentDataSource,
    ): Boolean {
        val hasNewMeasurements = CarrierMeasurementsHelper.checkHasNewMeasurements(
            newWeight = newMeasurements.toWeight(),
            newDimension = newMeasurements.toDimension(),
            existingWeight = existing?.toWeight(),
            existingDimension = existing?.toDimension(),
            trackingCode = dbShipment.trackingCode,
            shipmentToken = dbShipment.token,
        )
        if (!hasNewMeasurements) return false

        physicalMeasurementsWriter.create(
            session = session,
            measurements = newMeasurements,
            dbShipment = dbShipment,
            source = source,
        )
        return true
    }

    /** Result of [updateShipment]: the published event and whether this call wrote a new measurements row. */
    data class ShipmentUpdateResult(
        val event: ShipmentEvent,
        val wroteNewMeasurements: Boolean,
    )
}
