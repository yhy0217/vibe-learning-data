package com.faire.vendor.fedex

import com.faire.address.Country
import com.faire.address.from
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.hasPositiveValues
import com.faire.core.protos.toImperial
import com.faire.proto.data.Address
import com.faire.proto.data.Shipment
import com.faire.proto.data.StateOrProvince
import com.faire.proto.fedex.FedExTrackByTrackingNumberResponse
import com.faire.proto.fedex.FedExTrackByTrackingNumberResponse.Output.CompleteTrackResult.TrackResult
import com.faire.shipments.shipment_tracking.TrackDataService
import com.faire.shipments.shipment_tracking.TrackDataService.Companion.TrackedData
import jakarta.inject.Inject

private val logger = Logger.getLogger(ProductArea.SHIPPING)

class FedExTrackDataService @Inject internal constructor(
    private val fedExTrackApiClient: FedExTrackApiClient,
) : TrackDataService {
    override fun fetchTrackedData(
        shipments: List<Shipment>,
    ): List<TrackedData> {
        return shipments
            .asSequence()
            .chunked(15) // API limit is 15 tracking codes per request
            .flatMap { batch ->
                val trackingCodes = batch.mapNotNull { it.trackingCode }
                val response = fedExTrackApiClient.track(trackingCodes)
                batch.asSequence().mapNotNull { processFedExData(it, response) }
            }
            .toList()
    }

    private fun processFedExData(
        shipment: Shipment,
        response: FedExTrackByTrackingNumberResponse,
    ): TrackedData? {
        val result = response.output
            ?.completeTrackResults
            ?.firstOrNull { it.trackingNumber == shipment.trackingCode }

        if (result == null) {
            logger.warn(
                message = "Failed to fetch data from FedEx for tracking code: ${shipment.trackingCode}",
                metadata = logMetadata(shipment),
            )
            return null
        }

        val trackResult = if (result.trackResults.size > 1) {
            logger.warn(
                message = "Duplicate results from FedEx for trackingCode: ${shipment.trackingCode}",
                metadata = logMetadata(shipment),
            )
            result.trackResults.maxBy { it.scanEvents.first().date.orEmpty() }
        } else {
            result.trackResults.single()
        }

        // Note: EasyPost uses the same service string as FedEx
        val service = trackResult.serviceDetail?.type
        val weights = trackResult.packageDetails?.weightAndDimensions?.weight
        val weight = weights?.firstOrNull { it.unit == "LB" } ?: weights?.firstOrNull { it.unit == "KG" }
        val packageDimensions = trackResult.packageDetails?.weightAndDimensions?.dimensions
        val dimensions = packageDimensions?.firstOrNull { it.units == "IN" } ?: packageDimensions?.firstOrNull { it.units == "CM" }

        if (weight == null) {
            // This shouldn't happen, FedEx provides the weight on label creation
            logger.warn(
                message = "Missing weight for trackingCode: ${shipment.trackingCode}",
                metadata = logMetadata(shipment),
            )
            return null
        }

        val dimension = dimensions?.toFaireDimension()?.toImperial() // inches
        if (dimension == null) {
            // This happens if the parcel haven't been scanned yet
            logger.info(
                message = "Missing dimensions for trackingCode: ${shipment.trackingCode}",
                metadata = logMetadata(shipment),
            )
        } else if (!dimension.hasPositiveValues()) {
            logger.warn(
                message = "Ignoring invalid dimensions for trackingCode: ${shipment.trackingCode}",
                metadata = logMetadata(shipment),
            )
        }

        val shipFromAddress = getShipFromAddress(trackResult)

        val trackingCodeHasAssociatedShipments = trackResult.additionalTrackingInfo?.hasAssociatedShipments

        return TrackedData(
            shipment = shipment,
            service = service,
            dimension = dimension?.takeIf { it.hasPositiveValues() },
            weight = weight.toFaireWeight().toImperial(), // ounces
            shipFromAddress = shipFromAddress,
            trackingCodeHasAssociatedShipments = trackingCodeHasAssociatedShipments,
        )
    }

    private fun getShipFromAddress(
        trackResult: TrackResult,
    ): Address? {
        val firstScan = trackResult.scanEvents.lastOrNull() // first scan event (label created)
            ?.scanLocation
            ?: return null
        val originAddress = trackResult.originLocation?.locationContactAndAddress?.address
        // The first scan event doesn't have stateOrProvinceCode or city, so we use it from the origin address
        // The origin address doesn't have postal code, so we use it from the first scan
        // If they are incomplete we fall back to second scan event which should have both fields with information
        val location = if (firstScan.postalCode == null || firstScan.city == null || originAddress?.stateOrProvinceCode == null) {
            trackResult.scanEvents.reversed().getOrNull(1) // second scan event (pickup/in transit)
                ?.scanLocation
                ?: firstScan
        } else {
            firstScan
        }

        val countryCode = location.countryCode ?: originAddress?.countryCode
        val country = countryCode?.let {
            Country.fromIsoCode(it)
        }

        val stateCode = location.stateOrProvinceCode ?: originAddress?.stateOrProvinceCode
        val stateOrProvince = stateCode?.let {
            StateOrProvince.from(it, country)
        }
        val city = location.city ?: originAddress?.city

        // Only return address with enough information to fetch rates
        val isNotRatable = location.postalCode == null || country == null || stateOrProvince == null
        if (isNotRatable) {
            return null
        }

        return Address(
            city = city,
            postalCode = location.postalCode,
            country = country.iso3166alpha3.name,
            stateOrProvince = stateOrProvince,
            uspsType = location.residential?.let { isResidential ->
                if (isResidential) {
                    Address.UspsType.RESIDENTIAL
                } else {
                    Address.UspsType.COMMERCIAL
                }
            },
            iso3CountryCode = country.iso3166alpha3,
        )
    }

    private fun logMetadata(shipment: Shipment): Map<String, Map<String, String>> {
        return mapOf(
            "metadata" to mapOf(
                "carrier" to "FedEx",
                "trackingCode" to (shipment.trackingCode ?: ""),
                "shipmentToken" to (shipment.token ?: ""),
            ),
        )
    }

    /**
     * Fetches the master tracking number for a given tracking number.
     *
     * @param trackingNumber The tracking number to look up
     * @return The master tracking number if found, otherwise null
     */
    fun getMasterTrackingNumber(trackingNumber: String): String? {
        val response = try {
            fedExTrackApiClient.track(listOf(trackingNumber))
        } catch (e: Exception) {
            logger.error(
                message = "Failed to fetch master tracking number from FedEx for tracking code: $trackingNumber",
                metadata = mapOf(
                    "carrier" to "FedEx",
                    "trackingCode" to trackingNumber,
                    "error" to e.message.orEmpty(),
                ),
            )
            return null
        }

        val trackResult = response.output?.completeTrackResults?.firstOrNull { it.trackingNumber == trackingNumber }
        if (trackResult == null) {
            logger.info("No trackResults found for tracking code: $trackingNumber")
            return null
        }
        val additionalTrackingInfo = trackResult.trackResults.firstOrNull()?.additionalTrackingInfo
        if (additionalTrackingInfo == null) {
            logger.info("No additionalTrackingInfo found for tracking code: $trackingNumber")
            return null
        }
        val masterTrackingNumber = additionalTrackingInfo
            .packageIdentifiers
            .firstOrNull { it.type == STANDARD_TRACKING_CODE_GROUPING } // GROUP_MPS is not supported
            ?.values
            ?.firstOrNull()

        if (masterTrackingNumber == null) {
            logger.info("No master tracking number found for tracking code: $trackingNumber")
            return null
        }

        return masterTrackingNumber
    }

    companion object {
        const val STANDARD_TRACKING_CODE_GROUPING = "STANDARD_MPS"

        fun createForTesting(
            fedExTrackApiClient: FedExTrackApiClient,
        ): FedExTrackDataService {
            return FedExTrackDataService(
                fedExTrackApiClient = fedExTrackApiClient,
            )
        }
    }
}
