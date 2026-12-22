package com.faire.vendor.easypost.shipment_tracking

import com.faire.core.env.Env
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.Transactor
import com.faire.proto.data.ShipmentTrackingValidity
import com.faire.proto.easypost.EasyPostUserType
import com.faire.proto.shipping.api.ShipmentTracker
import com.faire.proto.shipping.api.ShipmentTracker.ShipmentTrackingCarrier
import com.faire.settings.Settings
import com.faire.settings.ShippingShipmentSetting
import com.faire.shipments.ShipmentCarrier
import com.faire.shipments.ShipmentCarrier.AMAZON_SHIPPING
import com.faire.shipments.ShipmentCarrier.AUSTRALIA_POST
import com.faire.shipments.ShipmentCarrier.BETTER_TRUCKS
import com.faire.shipments.ShipmentCarrier.CANADA_POST
import com.faire.shipments.ShipmentCarrier.CANPAR
import com.faire.shipments.ShipmentCarrier.DHL_ECOMMERCE
import com.faire.shipments.ShipmentCarrier.DHL_EXPRESS
import com.faire.shipments.ShipmentCarrier.DPD
import com.faire.shipments.ShipmentCarrier.DPDUK
import com.faire.shipments.ShipmentCarrier.EVRI
import com.faire.shipments.ShipmentCarrier.FEDEX
import com.faire.shipments.ShipmentCarrier.GSO
import com.faire.shipments.ShipmentCarrier.INTERLINK_EXPRESS
import com.faire.shipments.ShipmentCarrier.LA_POSTE
import com.faire.shipments.ShipmentCarrier.ONTRAC
import com.faire.shipments.ShipmentCarrier.PARCELFORCE
import com.faire.shipments.ShipmentCarrier.POSTNL
import com.faire.shipments.ShipmentCarrier.PUROLATOR
import com.faire.shipments.ShipmentCarrier.ROYAL_MAIL
import com.faire.shipments.ShipmentCarrier.SENDLE
import com.faire.shipments.ShipmentCarrier.UPS
import com.faire.shipments.ShipmentCarrier.UPS_DAP
import com.faire.shipments.ShipmentCarrier.UPS_SUREPOST
import com.faire.shipments.ShipmentCarrier.USPS
import com.faire.shipments.ShipmentCarrier.VEHO
import com.faire.shipments.ShipmentTrackerDetectionSkipPolicy
import com.faire.shipments.isShortDpdTrackingCode
import com.faire.shipments.shipment_tracking.ShipmentTrackerWriter
import com.faire.shipments.shipment_tracking.ShipmentTrackingService
import com.faire.shipments.shipment_tracking.vendor.extensions.hasValidTrackerStatus
import com.faire.shipments.shipment_tracking.vendor.extensions.toShipmentTracker
import com.faire.shipments.toFullDpdTrackingCode
import com.faire.shipments.toShipmentTrackingCarrier
import com.faire.shipping.persistence.queries.ShipmentTrackerQueries
import com.faire.shipping.proto.GetOrCreateShipmentTrackerRpcRequest.ShipmentTrackingData
import com.faire.shipping.trackers.actions.StagingTrackingCodeOverrideResolver
import com.faire.vendor.easypost.api.EasyPostShipmentTrackingApi
import com.faire.vendor.easypost.api.EasyPostShippingClient
import com.faire.vendor.easypost.shipment_tracking.EasyPostShipmentTrackingService.Companion.MetricResponseTypes.FAILURE
import com.faire.vendor.easypost.shipment_tracking.EasyPostShipmentTrackingService.Companion.MetricResponseTypes.SUCCESS
import com.faire.vendor.easypost.shipment_tracking.EasyPostShipmentTrackingService.Companion.MetricResponseTypes.UNKNOWN
import com.faire.vendor.easypost.shipment_tracking.metrics.EasyPostClientCreateTrackerRequestMetric
import com.faire.vendor.easypost.shipment_tracking.metrics.EasyPostClientCreateTrackerRequestMetric.Labels.SHIPMENT_CARRIER
import com.faire.vendor.easypost.shipment_tracking.metrics.EasyPostClientCreateTrackerResponseMetric
import com.faire.vendor.easypost.shipment_tracking.metrics.EasyPostClientCreateTrackerResponseMetric.Labels.INPUT_SHIPMENT_CARRIER
import com.faire.vendor.easypost.shipment_tracking.metrics.EasyPostClientCreateTrackerResponseMetric.Labels.OUTPUT_SHIPMENT_CARRIER
import com.faire.vendor.easypost.shipment_tracking.metrics.EasyPostClientCreateTrackerResponseMetric.Labels.TRACKING_RESULT
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

private val logger = Logger.getLogger(ProductArea.SHIPPING)

@Singleton
internal class EasyPostShipmentTrackingService @Inject constructor(
    private val easyPostShipmentTrackingApi: EasyPostShipmentTrackingApi,
    private val easyPostClient: EasyPostShippingClient,
    private val shipmentTrackerWriter: ShipmentTrackerWriter,
    private val settings: Settings,
    private val env: Env,
    private val stagingFakeTrackerFactory: StagingFakeTrackerFactory,
    private val stagingTrackingCodeOverrideResolver: StagingTrackingCodeOverrideResolver,
    @CrdbDefaultCustom private val transactor: Transactor,
) : ShipmentTrackingService {
    override fun getTracker(carrier: ShipmentTrackingCarrier?, vendorTrackerId: String): ShipmentTracker? {
        if (stagingFakeTrackerFactory.isFakeTrackerId(vendorTrackerId)) {
            return getStagingFakeTracker(vendorTrackerId)
        }
        return easyPostShipmentTrackingApi.getTrackerById(carrier, vendorTrackerId)
    }

    private fun getStagingFakeTracker(vendorTrackerId: String): ShipmentTracker? {
        val storedTracker = transactor.callReplicaReadOnly { session ->
            ShipmentTrackerQueries.findByVendorTrackerId(session, vendorTrackerId).lastOrNull()?.let {
                StoredFakeTracker(trackingCode = it.trackingCode, carrier = it.carrier, createdAt = it.createdAt)
            }
        }
        val trackingCode = storedTracker?.trackingCode ?: return null
        return stagingFakeTrackerFactory.rebuildFromStoredTracker(
            vendorTrackerId = vendorTrackerId,
            trackingCode = trackingCode,
            carrier = storedTracker.carrier,
            createdAt = storedTracker.createdAt,
        )
    }

    override fun createTracker(
        trackingCode: String,
        carrier: ShipmentCarrier?,
        shipmentToken: String?,
    ): ShipmentTracker? {
        val shipmentTracker = easyPostShipmentTrackingApi.createTracker(trackingCode, carrier)
        shipmentTrackerWriter.saveTracker(shipmentTracker, trackingCode, shipmentToken)

        return shipmentTracker
    }

    override fun getOrCreateTracker(
        shipmentTrackingData: ShipmentTrackingData,
    ): ShipmentTracker? {
        // First let's see if we have a can fetch tracker for tracker id, then try shipment id
        val carrier = ShipmentCarrier.fromClientString(shipmentTrackingData.carrier) // can be null
        val stagingFakeTracker = createStagingFakeTracker(shipmentTrackingData, carrier)
        if (stagingFakeTracker != null) return stagingFakeTracker

        val existingTracker = shipmentTrackingData.vendorTrackerId?.let { getTracker(carrier?.toShipmentTrackingCarrier(), it) }
        if (existingTracker != null && existingTracker.trackingCode == shipmentTrackingData.trackingCode) {
            return existingTracker
        }

        val userType = if (carrier == UPS_DAP) {
            EasyPostUserType.CHILD_USER
        } else {
            EasyPostUserType.PARENT_USER
        }
        val existingShipment = shipmentTrackingData.vendorShipmentId?.let {
            easyPostClient.getShipment(userType = userType, shipmentId = it)
        }
        if (existingShipment?.tracker != null) return existingShipment.tracker?.toShipmentTracker()

        if (shipmentTrackingData.trackingCode.isNullOrEmpty()) {
            logger.info("No tracking available for shipment ${shipmentTrackingData.shipmentToken}")
            return null
        }

        if (ShipmentTrackerDetectionSkipPolicy.shouldSkipTrackerDetection(
                settings = settings,
                brandProvidedCarrier = shipmentTrackingData.brandProvidedCarrier,
                provider = shipmentTrackingData.carrier,
            )
        ) {
            return null
        }

        // Finally, let's attempt to get a new tracker
        val trackingCodeToAttempt = getValidatedTrackingCode(shipmentTrackingData.trackingCode!!, carrier)

        if (trackingCodeToAttempt == null) {
            logger.warn("Unable to get any tracker for shipment ${shipmentTrackingData.shipmentToken}")
            return null
        }

        logger.info(
            "Attempting to create tracker with $carrier for ${shipmentTrackingData.shipmentToken}"
                + " with trackingCode ${shipmentTrackingData.trackingCode}",
        )
        val inputCarrierName = carrier?.name ?: "null"
        EasyPostClientCreateTrackerRequestMetric.increment(
            SHIPMENT_CARRIER withValue inputCarrierName,
        )

        // If carrier is null EasyPost will try to auto-detect the carrier
        val shipmentTracker = createTracker(
            trackingCode = trackingCodeToAttempt,
            carrier = carrier,
            shipmentToken = shipmentTrackingData.shipmentToken,
        )

        if (shipmentTracker == null) {
            logger.info("Attempting carrier $carrier for trackingCode ${shipmentTrackingData.trackingCode} failed")
            EasyPostClientCreateTrackerResponseMetric.increment(
                INPUT_SHIPMENT_CARRIER withValue inputCarrierName,
                TRACKING_RESULT withValue FAILURE,
                OUTPUT_SHIPMENT_CARRIER withValue "null",
            )
            logger.warn("Unable to get any tracker for shipment ${shipmentTrackingData.shipmentToken}")
            return null
        }

        if (shipmentTracker.hasValidTrackerStatus()) {
            logger.info("Attempting carrier $carrier for trackingCode ${shipmentTrackingData.trackingCode} succeeded")
            EasyPostClientCreateTrackerResponseMetric.increment(
                INPUT_SHIPMENT_CARRIER withValue inputCarrierName,
                TRACKING_RESULT withValue SUCCESS,
                OUTPUT_SHIPMENT_CARRIER
                    withValue (shipmentTracker.carrier?.name ?: "null"),
            )

            return shipmentTracker
        }

        logger.info("Attempting carrier $carrier for trackingCode ${shipmentTrackingData.trackingCode} unknown status")
        EasyPostClientCreateTrackerResponseMetric.increment(
            INPUT_SHIPMENT_CARRIER withValue inputCarrierName,
            TRACKING_RESULT withValue UNKNOWN,
            OUTPUT_SHIPMENT_CARRIER
                withValue (shipmentTracker.carrier?.name ?: "null"),
        )
        // We have a tracker with an invalid tracking status.  Some EasyPost carriers (eg. DPD) have
        // additional carrier names that we need to retry tracker creation with (eg. Interlink Express for DPD).
        return retryCreateTracker(
            existingTracker = shipmentTracker,
            carrier = carrier,
            trackingCode = shipmentTrackingData.trackingCode!!,
            shipmentToken = shipmentTrackingData.shipmentToken,
        )
    }

    override fun getValidatedTrackingCode(trackingCode: String, carrier: ShipmentCarrier?): String? {
        return when {
            env.isStagingOrPrerelease -> {
                // don't track non-easypost test codes in staging and E2Es since they're guaranteed failures
                val shouldCreateTrackers = settings.get(ShippingShipmentSetting.CREATE_STAGING_SHIPPING_TRACKERS_FOR_TEST_CODES)
                if (isTestTrackingCode(trackingCode) && shouldCreateTrackers) trackingCode else null
            }
            trackingCode.isShortDpdTrackingCode(carrier) ->
                // Brands often to give us 10-digit DPDUK tracking codes, which need to be prepended with 1597 to properly track
                trackingCode.toFullDpdTrackingCode()
            else ->
                trackingCode
        }
    }

    override fun testTrackingCodes(trackingCodes: List<String>): List<String> {
        return trackingCodes.filter(::isTestTrackingCode)
    }

    private fun createStagingFakeTracker(
        shipmentTrackingData: ShipmentTrackingData,
        carrier: ShipmentCarrier?,
    ): ShipmentTracker? {
        if (!env.isStagingOrPrerelease || shipmentTrackingData.isShipWithFaire == true) return null
        val trackingCode = shipmentTrackingData.trackingCode?.takeIf { it.isNotEmpty() } ?: return null
        val validityOverride = stagingTrackingCodeOverrideResolver.resolve(trackingCode)
        if (validityOverride != null && validityOverride.validationResult != ShipmentTrackingValidity.VALID) {
            return null
        }
        if (ShipmentTrackerDetectionSkipPolicy.shouldSkipTrackerDetection(
                settings = settings,
                brandProvidedCarrier = shipmentTrackingData.brandProvidedCarrier,
                provider = shipmentTrackingData.carrier,
            )
        ) {
            return null
        }

        val shipmentTracker = stagingFakeTrackerFactory.createForTrackingCode(
            trackingCode = trackingCode,
            carrier = carrier,
            shipmentToken = shipmentTrackingData.shipmentToken,
        ) ?: return null
        logger.info(
            "Created staging fake ${shipmentTracker.status} tracker with $carrier for " +
                "${shipmentTrackingData.shipmentToken} with trackingCode $trackingCode",
        )
        shipmentTrackerWriter.saveTracker(shipmentTracker, trackingCode, shipmentTrackingData.shipmentToken)
        return shipmentTracker
    }

    private fun isTestTrackingCode(trackingCode: String): Boolean {
        return trackingCode in EASYPOST_TEST_TRACKING_CODES
    }

    private fun retryCreateTracker(
        existingTracker: ShipmentTracker,
        carrier: ShipmentCarrier?,
        trackingCode: String,
        shipmentToken: String?,
    ): ShipmentTracker {
        val newTracker = when (carrier) {
            // For DPD and DPDUK trackers that have an "unknown" status, EasyPost recommends that
            // we retry the "create tracker" call and set the carrier as INTERLINK_EXPRESS.
            // This is because Interlink Express is a subsidiary of DPD and EasyPost (unfortunately) handles
            // the DPD and Interlink Express separately.
            DPD,
            DPDUK,
            -> {
                // The initial createTracker call can return an invalid "unknown" status.
                // This is because EasyPost may not have received a tracking status during the "createTracker" request.
                // As a result, EasyPost recommends that we follow-up all "createTracker" calls with a "getTracker" call when
                // creating a new tracker.  The long-term solution is to use Webhooks.
                val newTracker = easyPostShipmentTrackingApi.createTracker(trackingCode, INTERLINK_EXPRESS)
                newTracker?.vendorTrackerId?.let { vendorTrackerId ->
                    easyPostShipmentTrackingApi.getTrackerById(carrier.toShipmentTrackingCarrier(), vendorTrackerId)
                }
            }
            AUSTRALIA_POST,
            BETTER_TRUCKS,
            CANADA_POST,
            CANPAR,
            DHL_ECOMMERCE,
            DHL_EXPRESS,
            EVRI,
            FEDEX,
            GSO,
            INTERLINK_EXPRESS,
            LA_POSTE,
            ONTRAC,
            PARCELFORCE,
            POSTNL,
            PUROLATOR,
            ROYAL_MAIL,
            SENDLE,
            UPS,
            UPS_DAP,
            UPS_SUREPOST,
            USPS,
            VEHO,
            AMAZON_SHIPPING,
            ShipmentCarrier.ACCURATE,
            ShipmentCarrier.APC,
            ShipmentCarrier.ASENDIA_USA,
            ShipmentCarrier.BLUESTREAK,
            ShipmentCarrier.CHRONOPOST,
            ShipmentCarrier.COURIER_EXPRESS,
            ShipmentCarrier.COURIERS_PLEASE,
            ShipmentCarrier.CS_LOGISTICS,
            ShipmentCarrier.DAI_POST,
            ShipmentCarrier.DEUTSCHE_POST,
            ShipmentCarrier.DEUTSCHE_POST_UK,
            ShipmentCarrier.DHL_PAKET,
            ShipmentCarrier.ESTAFETA,
            ShipmentCarrier.FIRST_CHOICE,
            ShipmentCarrier.GIO,
            ShipmentCarrier.HAILIFY,
            ShipmentCarrier.JET,
            ShipmentCarrier.JITSU,
            ShipmentCarrier.LASER_SHIP,
            ShipmentCarrier.LOOMIS_EXPRESS,
            ShipmentCarrier.LSO,
            ShipmentCarrier.OPTIMA,
            ShipmentCarrier.OSM_WORLDWIDE,
            ShipmentCarrier.PARCLL,
            ShipmentCarrier.PASSPORT_GLOBAL,
            ShipmentCarrier.QUICK,
            ShipmentCarrier.ROVER,
            ShipmentCarrier.SF_EXPRESS,
            ShipmentCarrier.SMART_KARGO,
            ShipmentCarrier.SONIC,
            ShipmentCarrier.SPEE_DEE,
            ShipmentCarrier.TCC,
            ShipmentCarrier.TFORCE,
            ShipmentCarrier.UDS,
            ShipmentCarrier.UNIUNI,
            ShipmentCarrier.YANWEN,
            ShipmentCarrier.AAA_COOPER,
            ShipmentCarrier.ABF_FREIGHT,
            ShipmentCarrier.A_DUIE_PYLE,
            ShipmentCarrier.AVERITT,
            ShipmentCarrier.DAYLIGHT_TRANSPORT,
            ShipmentCarrier.DAYTON_FREIGHT,
            ShipmentCarrier.ESTES_EXPRESS,
            ShipmentCarrier.OLD_DOMINION,
            ShipmentCarrier.PITT_OHIO,
            ShipmentCarrier.R_L_CARRIERS,
            ShipmentCarrier.ROADRUNNER,
            ShipmentCarrier.SAIA,
            ShipmentCarrier.SOUTHEASTERN_FREIGHT_LINES,
            ShipmentCarrier.TFORCE_FREIGHT,
            ShipmentCarrier.XPO,
            null,
            -> null
        } ?: return existingTracker

        shipmentTrackerWriter.saveTracker(newTracker, trackingCode, shipmentToken)

        return if (newTracker.hasValidTrackerStatus()) {
            newTracker
        } else {
            existingTracker
        }
    }

    companion object {
        // Metrics Identifiers
        private const val EASYPOST_CLIENT_PREFIX = "faire.easypost_client"
        private const val EASYPOST_CLIENT_CREATE_TRACKER = "$EASYPOST_CLIENT_PREFIX.create_tracker"
        const val EASYPOST_CLIENT_CREATE_TRACKER_REQUEST = "$EASYPOST_CLIENT_CREATE_TRACKER.request"
        const val EASYPOST_CLIENT_CREATE_TRACKER_RESPONSE = "$EASYPOST_CLIENT_CREATE_TRACKER.response"

        // Metrics label names
        const val INPUT_CARRIER = "input_carrier"
        const val OUTPUT_CARRIER = "output_carrier"
        const val OUTPUT_TRACKING_RESULT = "output_tracking_result"

        private val EASYPOST_TEST_TRACKING_CODES = setOf(
            "EZ1000000001",
            "EZ2000000002",
            "EZ3000000003",
            "EZ4000000004",
            "EZ5000000005",
            "EZ6000000006",
            "EZ7000000007",
        )

        // Metrics label values
        enum class MetricResponseTypes {
            SUCCESS,
            UNKNOWN,
            FAILURE,
        }
    }
}

private data class StoredFakeTracker(
    val trackingCode: String?,
    val carrier: ShipmentTrackingCarrier,
    val createdAt: DateTime,
)
