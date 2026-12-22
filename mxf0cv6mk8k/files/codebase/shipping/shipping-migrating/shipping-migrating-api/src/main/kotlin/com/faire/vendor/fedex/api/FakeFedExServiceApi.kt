package com.faire.vendor.fedex.api

import com.faire.api.ApiException.Companion.unprocessableEntity
import com.faire.common.pop
import com.faire.common.test.ResettableFake
import com.faire.core.protos.toUnit
import com.faire.proto.fedex.Address
import com.faire.proto.fedex.FedExAssociatedShipmentsRequest
import com.faire.proto.fedex.FedExAssociatedShipmentsResponse
import com.faire.proto.fedex.FedExAssociatedShipmentsResponse.AssociatedShipmentsOutput
import com.faire.proto.fedex.FedExCancelPickupRequest
import com.faire.proto.fedex.FedExCancelPickupResponse
import com.faire.proto.fedex.FedExCancelPickupResponse.CancelPickupOutput
import com.faire.proto.fedex.FedExCreatePickupRequest
import com.faire.proto.fedex.FedExCreatePickupResponse
import com.faire.proto.fedex.FedExCreatePickupResponse.CreatePickupOutput
import com.faire.proto.fedex.FedExErrorResponse
import com.faire.proto.fedex.FedExPickupAvailabilityRequest
import com.faire.proto.fedex.FedExPickupAvailabilityResponse
import com.faire.proto.fedex.FedExPickupAvailabilityResponse.PickupAccessTime
import com.faire.proto.fedex.FedExPickupAvailabilityResponse.PickupAvailabilityOutput
import com.faire.proto.fedex.FedExPickupAvailabilityResponse.PickupScheduleOption
import com.faire.proto.fedex.FedExTrackByTrackingNumberRequest
import com.faire.proto.fedex.FedExTrackByTrackingNumberResponse
import com.faire.proto.fedex.FedExTrackByTrackingNumberResponse.Output
import com.faire.proto.fedex.FedExTrackByTrackingNumberResponse.Output.CompleteTrackResult
import com.faire.proto.fedex.FedExTrackByTrackingNumberResponse.Output.CompleteTrackResult.TrackResult
import com.faire.proto.fedex.FedExTrackByTrackingNumberResponse.Output.CompleteTrackResult.TrackResult.AdditionalTrackingInfo
import com.faire.proto.fedex.FedExTrackByTrackingNumberResponse.Output.CompleteTrackResult.TrackResult.Location
import com.faire.proto.fedex.FedExTrackByTrackingNumberResponse.Output.CompleteTrackResult.TrackResult.Location.LocationContactAndAddress
import com.faire.proto.fedex.FedExTrackByTrackingNumberResponse.Output.CompleteTrackResult.TrackResult.PackageDetails
import com.faire.proto.fedex.FedExTrackByTrackingNumberResponse.Output.CompleteTrackResult.TrackResult.PackageDetails.PackageDescription
import com.faire.proto.fedex.FedExTrackByTrackingNumberResponse.Output.CompleteTrackResult.TrackResult.PackageDetails.WeightAndDimensions
import com.faire.proto.fedex.FedExTrackByTrackingNumberResponse.Output.CompleteTrackResult.TrackResult.ScanEvent
import com.faire.proto.fedex.FedExTrackByTrackingNumberResponse.Output.CompleteTrackResult.TrackResult.ServiceDetail
import com.faire.proto.measurements.Dimension
import com.faire.proto.measurements.DistanceUnit
import com.faire.proto.measurements.MassUnit
import com.faire.proto.measurements.Weight
import com.faire.retrofit.FakeCall
import com.google.gson.Gson
import retrofit2.Call
import java.util.LinkedList
import java.util.Queue
import com.faire.proto.fedex.Dimensions as FedExDimensions
import com.faire.proto.fedex.Weight as FedExWeight

private val DEFAULT_ORIGIN_LOCATION = Location(
    locationContactAndAddress = LocationContactAndAddress(
        address = Address(
            city = "POST FALLS",
            stateOrProvinceCode = "ID",
            countryCode = "US",
            residential = false,
            countryName = "United States",
        ),
    ),
)

private val DEFAULT_SCAN_EVENTS = listOf(
    ScanEvent(
        date = "2014-01-09T13:31:00-05:00",
        eventType = "DL",
        eventDescription = "Delivered",
        exceptionCode = "",
        exceptionDescription = "",
        scanLocation = Address(
            streetLines = listOf(""),
            city = "Norton",
            stateOrProvinceCode = "VA",
            postalCode = "24273",
            countryCode = "US",
            residential = false,
        ),
        locationType = "DELIVERY_LOCATION",
        derivedStatusCode = "DL",
        derivedStatus = "Delivered",
    ),
    ScanEvent(
        date = "2014-01-09T04:18:00-05:00",
        eventType = "OD",
        eventDescription = "On FedEx vehicle for delivery",
        exceptionCode = "",
        exceptionDescription = "",
        scanLocation = Address(
            streetLines = listOf(""),
            city = "KINGSPORT",
            stateOrProvinceCode = "TN",
            postalCode = "37663",
            countryCode = "US",
            residential = false,
        ),
        locationId = "0376",
        locationType = "VEHICLE",
        derivedStatusCode = "IT",
        derivedStatus = "In transit",
    ),
    ScanEvent(
        date = "2014-01-09T04:09:00-05:00",
        eventType = "AR",
        eventDescription = "At local FedEx facility",
        exceptionCode = "",
        exceptionDescription = "",
        scanLocation = Address(
            streetLines = listOf(""),
            city = "KINGSPORT",
            stateOrProvinceCode = "TN",
            postalCode = "37663",
            countryCode = "US",
            residential = false,
        ),
        locationId = "0376",
        locationType = "DESTINATION_FEDEX_FACILITY",
        derivedStatusCode = "IT",
        derivedStatus = "In transit",
    ),
    ScanEvent(
        date = "2014-01-08T23:26:00-05:00",
        eventType = "IT",
        eventDescription = "In transit",
        exceptionCode = "",
        exceptionDescription = "",
        scanLocation = Address(
            streetLines = listOf(""),
            city = "KNOXVILLE",
            stateOrProvinceCode = "TN",
            postalCode = "37921",
            countryCode = "US",
            residential = false,
        ),
        locationId = "0379",
        locationType = "FEDEX_FACILITY",
        derivedStatusCode = "IT",
        derivedStatus = "In transit",
    ),
    ScanEvent(
        date = "2014-01-03T19:12:30-08:00",
        eventType = "DP",
        eventDescription = "Left FedEx origin facility",
        exceptionCode = "",
        exceptionDescription = "",
        scanLocation = Address(
            streetLines = listOf(""),
            city = "SPOKANE",
            stateOrProvinceCode = "WA",
            postalCode = "99216",
            countryCode = "US",
            residential = false,
        ),
        locationId = "0992",
        locationType = "ORIGIN_FEDEX_FACILITY",
        derivedStatusCode = "IT",
        derivedStatus = "In transit",
    ),
    ScanEvent(
        date = "2014-01-03T18:33:00-08:00",
        eventType = "AR",
        eventDescription = "Arrived at FedEx location",
        exceptionCode = "",
        exceptionDescription = "",
        scanLocation = Address(
            streetLines = listOf(""),
            city = "SPOKANE",
            stateOrProvinceCode = "WA",
            postalCode = "99216",
            countryCode = "US",
            residential = false,
        ),
        locationId = "0992",
        locationType = "FEDEX_FACILITY",
        derivedStatusCode = "IT",
        derivedStatus = "In transit",
    ),
    ScanEvent(
        date = "2014-01-03T15:00:00-08:00",
        eventType = "PU",
        eventDescription = "Picked up",
        exceptionCode = "",
        exceptionDescription = "",
        scanLocation = Address(
            streetLines = listOf(""),
            city = "SPOKANE",
            stateOrProvinceCode = "WA",
            postalCode = "99216",
            countryCode = "US",
            residential = false,
        ),
        locationId = "0992",
        locationType = "PICKUP_LOCATION",
        derivedStatusCode = "PU",
        derivedStatus = "Picked up",
    ),
    ScanEvent(
        date = "2014-01-03T14:31:00-08:00",
        eventType = "OC",
        eventDescription = "Shipment information sent to FedEx",
        exceptionCode = "",
        exceptionDescription = "",
        scanLocation = Address(
            streetLines = listOf(""),
            city = "POST FALLS",
            postalCode = "83854",
            countryCode = "US",
            residential = false,
        ),
        locationType = "CUSTOMER",
        derivedStatusCode = "IN",
        derivedStatus = "Initiated",
    ),
)

/**
 * Fake [FedExServiceApi] with mocked responses
 */
class FakeFedExServiceApi : FedExServiceApi, ResettableFake {
    var lastCancelPickupRequest: FedExCancelPickupRequest? = null
    var lastCreatePickupRequest: FedExCreatePickupRequest? = null
    val pickupAvailabilityRequests: MutableList<FedExPickupAvailabilityRequest> = mutableListOf()

    private val gson = Gson()
    private var nextCreatePickupError: FedExErrorResponse.Error? = null
    private var nextCancelPickupError: FedExErrorResponse.Error? = null
    private var nextPickupAvailabilityError: FedExErrorResponse.Error? = null
    private val unavailablePickupDates: MutableSet<String> = mutableSetOf()
    private val masterByTrackingNumber: MutableMap<String, String> = mutableMapOf()
    private val nextTrackError: Queue<FedExErrorResponse.Error?> = LinkedList()
    private var nextAssociatedError: FedExErrorResponse.Error? = null
    private var trackedWeightAndDimensions = defaultWeightAndDimensions()
    private var trackedScanEvents = DEFAULT_SCAN_EVENTS.toList()
    private var trackedOriginLocation: Location? = DEFAULT_ORIGIN_LOCATION

    override fun reset() {
        lastCancelPickupRequest = null
        lastCreatePickupRequest = null
        pickupAvailabilityRequests.clear()
        nextPickupAvailabilityError = null
        unavailablePickupDates.clear()
        nextCreatePickupError = null
        nextCancelPickupError = null
        masterByTrackingNumber.clear()
        nextTrackError.clear()
        nextAssociatedError = null
        trackedWeightAndDimensions = defaultWeightAndDimensions()
        trackedScanEvents = DEFAULT_SCAN_EVENTS.toList()
        trackedOriginLocation = DEFAULT_ORIGIN_LOCATION
    }

    fun setMasterForTrackingNumber(trackingNumber: String, masterTrackingNumber: String) {
        masterByTrackingNumber[trackingNumber] = masterTrackingNumber
    }

    fun failNextTrack(error: FedExErrorResponse.Error?) {
        nextTrackError.add(error)
    }

    fun failNextAssociatedShipments(error: FedExErrorResponse.Error) {
        nextAssociatedError = error
    }

    fun failNextCreatePickup(error: FedExErrorResponse.Error) {
        nextCreatePickupError = error
    }

    fun failNextPickupAvailability(error: FedExErrorResponse.Error) {
        nextPickupAvailabilityError = error
    }

    fun markPickupDateUnavailable(date: String) {
        unavailablePickupDates.add(date)
    }

    fun failNextCancelPickup(error: FedExErrorResponse.Error) {
        nextCancelPickupError = error
    }

    // Note that FedEx uses integers for the dimensions values (no decimals)
    fun setTrackedWeightAndDimensions(weight: Weight?, dimension: Dimension?) {
        trackedWeightAndDimensions = WeightAndDimensions(
            weight = weight?.let { value ->
                listOf(
                    value.toUnit(MassUnit.KILOGRAMS).toFedExWeight(),
                    value.toUnit(MassUnit.POUNDS).toFedExWeight(),
                )
            } ?: listOf(),
            dimensions = dimension?.let { value ->
                listOf(
                    value.toUnit(DistanceUnit.CENTIMETERS).toFedExDimensions(),
                    value.toUnit(DistanceUnit.INCHES).toFedExDimensions(),
                )
            } ?: listOf(),
        )
    }

    fun setTrackedScanEvents(scanEvents: List<ScanEvent>) {
        trackedScanEvents = scanEvents
    }

    fun setTrackedOriginLocation(originLocation: Location?) {
        trackedOriginLocation = originLocation
    }

    override fun checkPickupAvailability(
        request: FedExPickupAvailabilityRequest,
    ): Call<FedExPickupAvailabilityResponse> {
        pickupAvailabilityRequests.add(request)
        if (nextPickupAvailabilityError != null) {
            val response = FedExErrorResponse(
                transactionId = "7b0f1d4f-15e4-4ccf-ab49-2db7c68c058c",
                errors = listOf(nextPickupAvailabilityError!!),
            )
            nextPickupAvailabilityError = null
            return FakeCall.mockError(400) {
                gson.toJson(response)
            }
        }

        val options = if (request.dispatchDate in unavailablePickupDates) {
            listOf()
        } else {
            listOf(
                PickupScheduleOption(
                    carrier = request.carriers.firstOrNull(),
                    pickupDate = request.dispatchDate,
                    cutOffTime = "14:00:00",
                    accessTime = PickupAccessTime(hours = 4, minutes = 0),
                    defaultReadyTime = "09:00:00",
                    available = true,
                ),
            )
        }
        return FakeCall.mockSuccess {
            FedExPickupAvailabilityResponse(
                transactionId = "5a7d2c0e-3b0a-4f2f-9d51-0f5f6a0d3a11",
                output = PickupAvailabilityOutput(options = options),
            )
        }
    }

    override fun createPickup(
        request: FedExCreatePickupRequest,
    ): Call<FedExCreatePickupResponse> {
        lastCreatePickupRequest = request
        if (nextCreatePickupError != null) {
            val response = FedExErrorResponse(
                transactionId = "7b0f1d4f-15e4-4ccf-ab49-2db7c68c058c",
                errors = listOf(nextCreatePickupError!!),
            )
            nextCreatePickupError = null
            return FakeCall.mockError(400) {
                gson.toJson(response)
            }
        }

        return when (request.carrierCode) {
            "FDXE" -> {
                FakeCall.mockSuccess {
                    FedExCreatePickupResponse(
                        transactionId = "d16335d1-de15-49e4-9e05-0838adb9c1e9",
                        output = CreatePickupOutput(
                            pickupConfirmationCode = "3208",
                            location = "NQAA",
                        ),
                    )
                }
            }
            "FDXG" -> {
                FakeCall.mockSuccess {
                    FedExCreatePickupResponse(
                        transactionId = "7e3863cb-5932-4868-9086-5c68a3876414",
                        output = CreatePickupOutput(
                            pickupConfirmationCode = "CPU14541630",
                        ),
                    )
                }
            }
            else -> {
                FakeCall.mockError(422) {
                    val error = FedExErrorResponse(
                        transactionId = "7b0f1d4f-15e4-4ccf-ab49-2db7c68c058c",
                        errors = listOf(
                            FedExErrorResponse.Error(
                                code = "INVALID.INPUT.EXCEPTION",
                                message = "Invalid field value in the enum carrierCode",
                            ),
                        ),
                    )
                    gson.toJson(error)
                }
            }
        }
    }

    override fun cancelPickup(
        request: FedExCancelPickupRequest,
    ): Call<FedExCancelPickupResponse> {
        lastCancelPickupRequest = request
        if (nextCancelPickupError != null) {
            val response = FedExErrorResponse(
                transactionId = "7b0f1d4f-15e4-4ccf-ab49-2db7c68c058c",
                errors = listOf(nextCancelPickupError!!),
            )
            nextCancelPickupError = null
            return FakeCall.mockError(400) {
                gson.toJson(response)
            }
        }

        return FakeCall.mockSuccess {
            FedExCancelPickupResponse(
                transactionId = "36f50ceb-aa98-4d4c-9ac1-0fbc647b9ddf",
                output = CancelPickupOutput(
                    pickupConfirmationCode = request.pickupConfirmationCode,
                    cancelConfirmationMessage = "Requested pickup has been cancelled Successfully.",
                ),
            )
        }
    }

    override fun trackByTrackingNumber(
        request: FedExTrackByTrackingNumberRequest,
    ): Call<FedExTrackByTrackingNumberResponse> {
        val error = if (nextTrackError.isNotEmpty()) nextTrackError.pop(1).first() else null
        if (error != null) {
            return FakeCall.mockError(400) { gson.toJson(FedExErrorResponse(errors = listOf(error))) }
        }
        if (request.trackingInfo.firstOrNull()?.trackingNumberInfo?.trackingNumber.isNullOrEmpty()) {
            return FakeCall.mockError(422) {
                val response = FedExErrorResponse(
                    errors = listOf(
                        FedExErrorResponse.Error(
                            code = "INVALID.INPUT.EXCEPTION",
                            message = "Validation failed for object='trackingNumbersRequest'. Error count: 1",
                        ),
                    ),
                )
                gson.toJson(response)
            }
        }

        return FakeCall.mockSuccess {
            FedExTrackByTrackingNumberResponse(
                transactionId = "mock-id",
                output = Output(
                    completeTrackResults = request.trackingInfo.map { trackingInfo ->
                        val requestedTrackingNumber = trackingInfo.trackingNumberInfo?.trackingNumber
                        val masterTrackingNumber = requestedTrackingNumber?.let { masterByTrackingNumber[it] }
                        CompleteTrackResult(
                            trackingNumber = trackingInfo.trackingNumberInfo?.trackingNumber,
                            trackResults = listOf(
                                TrackResult(
                                    trackingNumberInfo = trackingInfo.trackingNumberInfo?.copy(
                                        carrierCode = "FDXG",
                                        trackingNumberUniqueId = "12013~122816215025810~FDEG",
                                    ),
                                    serviceDetail = ServiceDetail(
                                        description = "FedEx Ground",
                                        shortDescription = "FG",
                                        type = "FEDEX_GROUND",
                                    ),
                                    packageDetails = PackageDetails(
                                        packagingDescription = PackageDescription(
                                            type = "YOUR_PACKAGING",
                                            description = "Package",
                                        ),
                                        physicalPackagingType = "PACKAGE",
                                        sequenceNumber = "1",
                                        count = "1",
                                        weightAndDimensions = trackedWeightAndDimensions,
                                        packageContent = listOf(),
                                    ),
                                    scanEvents = trackedScanEvents,
                                    originLocation = trackedOriginLocation,
                                    additionalTrackingInfo = AdditionalTrackingInfo(
                                        hasAssociatedShipments = masterTrackingNumber != null,
                                        packageIdentifiers = masterTrackingNumber?.let { master ->
                                            listOf(
                                                AdditionalTrackingInfo.PackageIdentifier(
                                                    type = "STANDARD_MPS",
                                                    values = listOf(master),
                                                    trackingNumberUniqueId = "12029",
                                                    carrierCode = "",
                                                ),
                                            )
                                        } ?: listOf(),
                                    ),
                                ),
                            ),
                        )
                    },
                ),
            )
        }
    }

    override fun getAssociatedShipments(
        request: FedExAssociatedShipmentsRequest,
    ): Call<FedExAssociatedShipmentsResponse> {
        if (nextAssociatedError != null) {
            val error = nextAssociatedError
            nextAssociatedError = null
            return FakeCall.mockError(400) { gson.toJson(FedExErrorResponse(errors = listOf(error!!))) }
        }
        // Mock implementation for associated shipments
        val masterTrackingNumber = request.masterTrackingNumberInfo?.trackingNumberInfo?.trackingNumber

        if (masterTrackingNumber.isNullOrEmpty()) {
            return FakeCall.mockError(422) {
                val response = FedExErrorResponse(
                    errors = listOf(
                        FedExErrorResponse.Error(
                            code = "INVALID.INPUT.EXCEPTION",
                            message = "Master tracking number is required",
                        ),
                    ),
                )
                gson.toJson(response)
            }
        }

        // return associations based on master number mappings provided to fake API
        val children = masterByTrackingNumber.mapNotNull { (k, v) -> if (v == masterTrackingNumber) k else null }
        val childTrackingNumbers = children + listOf(masterTrackingNumber)

        return FakeCall.mockSuccess {
            FedExAssociatedShipmentsResponse(
                transactionId = "mock-associated-shipments-id",
                output = AssociatedShipmentsOutput(
                    completeTrackResults = childTrackingNumbers.mapIndexed { index, trackingNumber ->
                        CompleteTrackResult(
                            trackingNumber = trackingNumber,
                            trackResults = listOf(
                                TrackResult(
                                    trackingNumberInfo = request.masterTrackingNumberInfo?.trackingNumberInfo?.copy(
                                        trackingNumber = trackingNumber,
                                        carrierCode = "FDXG",
                                        trackingNumberUniqueId = "12029~$trackingNumber~FDEG",
                                    ),
                                    serviceDetail = ServiceDetail(
                                        description = "FedEx Ground",
                                        shortDescription = "FG",
                                        type = "FEDEX_GROUND",
                                    ),
                                    packageDetails = PackageDetails(
                                        packagingDescription = PackageDescription(
                                            type = "YOUR_PACKAGING",
                                            description = "Package",
                                        ),
                                        physicalPackagingType = "PACKAGE",
                                        sequenceNumber = (index + 1).toString(),
                                        count = childTrackingNumbers.size.toString(),
                                        weightAndDimensions = trackedWeightAndDimensions,
                                        packageContent = listOf(),
                                    ),
                                    scanEvents = trackedScanEvents,
                                    originLocation = trackedOriginLocation,
                                    additionalTrackingInfo = AdditionalTrackingInfo(
                                        hasAssociatedShipments = true,
                                        packageIdentifiers = listOf(
                                            AdditionalTrackingInfo.PackageIdentifier(
                                                type = "STANDARD_MPS",
                                                values = listOf(masterTrackingNumber),
                                                trackingNumberUniqueId = "12029",
                                                carrierCode = "",
                                            ),
                                        ),
                                    ),
                                ),
                            ),
                        )
                    },
                ),
            )
        }
    }
}

fun Dimension.toFedExDimensions(): FedExDimensions {
    return FedExDimensions(
        length = length?.toInt(),
        width = width?.toInt(),
        height = height?.toInt(),
        units = when (unit) {
            DistanceUnit.CENTIMETERS -> "CM"
            DistanceUnit.INCHES -> "IN"
            // else
            DistanceUnit.FEETS,
            DistanceUnit.MILLIMETERS,
            DistanceUnit.METERS,
            DistanceUnit.YEARDS,
            DistanceUnit.DISTANCE_UNIT_UNKNOWN,
            null,
            -> throw unprocessableEntity("Unexpected dimension unit: $unit")
        },
    )
}

fun Weight.toFedExWeight(): FedExWeight {
    val newUnit = when (weightUnit) {
        MassUnit.KILOGRAMS -> "KG"
        MassUnit.POUNDS -> "LB"
        // else
        MassUnit.GRAMS,
        MassUnit.OUNCES,
        MassUnit.MASS_UNIT_UNKNOWN,
        null,
        -> throw unprocessableEntity("Unexpected mass unit: $weightUnit")
    }
    return FedExWeight(
        value_ = weightValue,
        unit = newUnit,
        units = newUnit,
    )
}

private fun defaultWeightAndDimensions() = WeightAndDimensions(
    weight = listOf(
        FedExWeight(
            value_ = 9.75,
            unit = "KG",
        ),
        FedExWeight(
            value_ = 21.5,
            unit = "LB",
        ),
    ),
    dimensions = listOf(
        FedExDimensions(
            length = 55,
            width = 43,
            height = 25,
            units = "CM",
        ),
        FedExDimensions(
            length = 22,
            width = 17,
            height = 10,
            units = "IN",
        ),
    ),
)
