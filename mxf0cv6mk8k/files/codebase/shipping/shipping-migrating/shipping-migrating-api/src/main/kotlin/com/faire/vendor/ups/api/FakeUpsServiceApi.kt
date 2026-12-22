package com.faire.vendor.ups.api

import com.faire.api.ApiException
import com.faire.common.test.ResettableFake
import com.faire.core.money.moneyOf
import com.faire.proto.currency.CurrencyUnit
import com.faire.proto.measurements.Dimension
import com.faire.proto.measurements.DistanceUnit
import com.faire.proto.measurements.MassUnit
import com.faire.proto.measurements.Weight
import com.faire.proto.ups.FormsHistoryDocumentID
import com.faire.proto.ups.UpsCancelPickupResponse
import com.faire.proto.ups.UpsCreatePickupRequest
import com.faire.proto.ups.UpsCreatePickupResponse
import com.faire.proto.ups.UpsErrorResponse
import com.faire.proto.ups.UpsGetPickupRateRequest
import com.faire.proto.ups.UpsGetPickupRateResponse
import com.faire.proto.ups.UpsPushDocumentsRequest
import com.faire.proto.ups.UpsPushDocumentsResponse
import com.faire.proto.ups.UpsRateResult
import com.faire.proto.ups.UpsResponse
import com.faire.proto.ups.UpsTrackResponse
import com.faire.proto.ups.UpsUploadDocumentRequest
import com.faire.proto.ups.UpsUploadDocumentResponse
import com.faire.retrofit.FakeCall
import com.faire.retrofit.FakeFailedCall
import com.google.gson.Gson
import retrofit2.Call

private const val RESPONSE_STATUS_CODE = "01"
private const val RESPONSE_STATUS_DESCRIPTION = "Success"
private val UPS_SUCCESS_RESPONSE = UpsResponse(
    responseStatus = UpsResponse.ResponseStatus(
        code = RESPONSE_STATUS_CODE,
        description = RESPONSE_STATUS_DESCRIPTION,
    ),
)
private const val PRN = "2929602E9CP"
private const val RATE_STATUS_CODE = "01"
private const val RATE_STATUS_DESCRIPTION = "Rate available"
private const val PICKUP_CANCEL_SUCCESS_CODE = "1"
private const val PICKUP_CANCEL_DESCRIPTION = "SUCCESS"

/**
 * Fake UpsServiceApi for testing.
 */
class FakeUpsServiceApi : UpsServiceApi, ResettableFake {
    private val gson = Gson()
    private var pushDocumentsError: UpsErrorResponse.Response.Error? = null
    private var uploadDocumentError: UpsErrorResponse.Response.Error? = null
    private var uploadDocumentException: Exception? = null
    private var createPickupError: UpsErrorResponse.Response.Error? = null
    private var getPickupError: UpsErrorResponse.Response.Error? = null
    private var nextPickupNumber: String? = null
    private var trackedDimension: UpsTrackResponse.TrackResponse.Shipment.Package.Dimension? =
        UpsTrackResponse.TrackResponse.Shipment.Package.Dimension(
            length = 39.00,
            width = 57.00,
            height = 46.00,
            unitOfDimension = "CM",
        )
    private var trackedWeight: UpsTrackResponse.TrackResponse.Shipment.Package.Weight? =
        UpsTrackResponse.TrackResponse.Shipment.Package.Weight(
            weight = 15.00,
            unitOfMeasurement = "KGS",
        )
    private var trackedService: UpsTrackResponse.TrackResponse.Shipment.Package.Service? =
        UpsTrackResponse.TrackResponse.Shipment.Package.Service(
            code = "661",
            levelCode = "011",
            description = "UPS® Standard",
        )
    var lastGetPickupRateRequest: UpsGetPickupRateRequest? = null
    var lastPushDocumentsRequest: UpsPushDocumentsRequest? = null
    var lastUploadDocumentRequest: UpsUploadDocumentRequest? = null
    var lastCreatePickupRequest: UpsCreatePickupRequest? = null
    var lastCancelPickupReferenceNumber: String? = null

    override fun reset() {
        pushDocumentsError = null
        uploadDocumentError = null
        uploadDocumentException = null
        createPickupError = null
        getPickupError = null
        nextPickupNumber = null
        trackedDimension = UpsTrackResponse.TrackResponse.Shipment.Package.Dimension(
            length = 39.00,
            width = 57.00,
            height = 46.00,
            unitOfDimension = "CM",
        )
        trackedWeight = UpsTrackResponse.TrackResponse.Shipment.Package.Weight(
            weight = 15.00,
            unitOfMeasurement = "KGS",
        )
        trackedService = UpsTrackResponse.TrackResponse.Shipment.Package.Service(
            code = "661",
            levelCode = "011",
            description = "UPS® Standard",
        )
        lastGetPickupRateRequest = null
        lastPushDocumentsRequest = null
        lastUploadDocumentRequest = null
        lastCreatePickupRequest = null
        lastCancelPickupReferenceNumber = null
    }

    fun failNextGetPickup(error: UpsErrorResponse.Response.Error) {
        getPickupError = error
    }

    fun failNextCreatePickup(error: UpsErrorResponse.Response.Error) {
        createPickupError = error
    }

    fun failNextPushDocuments(error: UpsErrorResponse.Response.Error) {
        pushDocumentsError = error
    }

    fun failNextUploadDocument(error: UpsErrorResponse.Response.Error) {
        uploadDocumentError = error
    }

    fun failNextUploadDocumentWithException(e: Exception) {
        uploadDocumentException = e
    }

    fun setNextPickupNumber(pickupNumber: String?) {
        nextPickupNumber = pickupNumber
    }

    fun setTrackedDimensions(dimension: Dimension?) {
        trackedDimension = dimension?.toUpsDimension()
    }

    fun setTrackedWeight(weight: Weight?) {
        trackedWeight = weight?.toUpsWeight()
    }

    fun setTrackedService(service: UpsTrackResponse.TrackResponse.Shipment.Package.Service?) {
        trackedService = service
    }

    override fun pushDocuments(request: UpsPushDocumentsRequest): Call<UpsPushDocumentsResponse> {
        lastPushDocumentsRequest = request
        return if (pushDocumentsError != null) {
            val error = pushDocumentsError!!
            pushDocumentsError = null
            failResponse(error)
        } else {
            FakeCall(
                response = UpsPushDocumentsResponse(
                    pushToImageRepositoryResponse = UpsPushDocumentsResponse.PushToImageRepositoryResponse(
                        response = UPS_SUCCESS_RESPONSE,
                        formsGroupID = "batchId",
                    ),
                ),
            )
        }
    }

    override fun uploadDocument(request: UpsUploadDocumentRequest): Call<UpsUploadDocumentResponse> {
        lastUploadDocumentRequest = request
        return if (uploadDocumentException != null) {
            throw uploadDocumentException!!
        } else if (uploadDocumentError != null) {
            val error = uploadDocumentError!!
            uploadDocumentError = null
            failResponse(error)
        } else {
            FakeCall(
                response = UpsUploadDocumentResponse(
                    uploadResponse = UpsUploadDocumentResponse.UploadResponse(
                        response = UPS_SUCCESS_RESPONSE,
                        formsHistoryDocumentID = FormsHistoryDocumentID(
                            documentID = "docId",
                        ),
                    ),
                ),
            )
        }
    }

    override fun getPickupRate(request: UpsGetPickupRateRequest, pickupType: String): Call<UpsGetPickupRateResponse> {
        lastGetPickupRateRequest = request
        if (getPickupError != null) {
            val error = getPickupError!!
            getPickupError = null
            return failResponse(error)
        }

        return FakeCall(
            response = UpsGetPickupRateResponse(
                pickupRateResponse = UpsGetPickupRateResponse.UpsPickupRateResponse(
                    rateResult = UpsRateResult(
                        grandTotalOfAllCharge = String.format("%.2f", PICKUP_COST.amountCents!!.toFloat() / 100),
                        currencyCode = PICKUP_COST.currency,
                    ),
                ),
            ),
        )
    }

    override fun createPickup(request: UpsCreatePickupRequest): Call<UpsCreatePickupResponse> {
        lastCreatePickupRequest = request

        if (createPickupError != null) {
            val error = createPickupError!!
            createPickupError = null
            return failResponse(error)
        }

        if (request.pickupCreationRequest?.pickupAddress?.contactName.isNullOrEmpty()) {
            return failResponse(
                error = UpsErrorResponse.Response.Error(
                    code = "9500530",
                    message = "Missing or invalid ContactName",
                ),
            )
        }

        val pickupNumber = nextPickupNumber ?: PRN
        nextPickupNumber = null // Reset after use, similar to error handling pattern

        return FakeCall(
            response = UpsCreatePickupResponse(
                pickupCreationResponse = UpsCreatePickupResponse.CreatePickupResponse(
                    response = UpsResponse(
                        responseStatus = UpsResponse.ResponseStatus(
                            code = RESPONSE_STATUS_CODE,
                            description = RESPONSE_STATUS_DESCRIPTION,
                        ),
                    ),
                    PRN = pickupNumber,
                    rateStatus = UpsCreatePickupResponse.CreatePickupResponse.RateStatus(
                        code = RATE_STATUS_CODE,
                        description = RATE_STATUS_DESCRIPTION,
                    ),
                    rateResult = UpsRateResult(
                        grandTotalOfAllCharge = String.format("%.2f", PICKUP_COST.amountCents!!.toFloat() / 100),
                        currencyCode = PICKUP_COST.currency,
                    ),
                ),
            ),
        )
    }

    override fun cancelPickup(cancelBy: String, pickupReferenceNumber: String): Call<UpsCancelPickupResponse> {
        lastCancelPickupReferenceNumber = pickupReferenceNumber
        return FakeCall(
            response = UpsCancelPickupResponse(
                pickupCancelResponse = UpsCancelPickupResponse.PickupCancelResponse(
                    response = UpsResponse(
                        responseStatus = UpsResponse.ResponseStatus(
                            code = PICKUP_CANCEL_SUCCESS_CODE,
                            description = PICKUP_CANCEL_DESCRIPTION,
                        ),
                    ),
                ),
            ),
        )
    }

    override fun track(
        inquiryNumber: String,
        transId: String,
        transactionSrc: String,
        locale: String?,
        returnSignature: String?,
        returnMilestones: String?,
        returnPOD: String?,
    ): Call<UpsTrackResponse> {
        return FakeCall.mockSuccess {
            UpsTrackResponse(
                trackResponse = UpsTrackResponse.TrackResponse(
                    shipment = listOf(
                        UpsTrackResponse.TrackResponse.Shipment(
                            inquiryNumber = inquiryNumber,
                            package_ = listOf(
                                UpsTrackResponse.TrackResponse.Shipment.Package(
                                    trackingNumber = inquiryNumber,
                                    service = trackedService,
                                    dimension = trackedDimension,
                                    weight = trackedWeight,
                                    activity = listOf(
                                        UpsTrackResponse.TrackResponse.Shipment.Package.Activity(
                                            location = UpsTrackResponse.TrackResponse.Shipment.Package.Activity.Location(
                                                address = UpsTrackResponse.Address(
                                                    countryCode = "US",
                                                    country = "US",
                                                ),
                                            ),
                                            status = UpsTrackResponse.Status(
                                                type = "M",
                                                description =
                                                "Shipper created a label, UPS has not received the package yet. ",
                                                code = "MP",
                                                statusCode = "003",
                                            ),
                                            date = "20250115",
                                            time = "085044",
                                            gmtDate = "20250115",
                                            gmtOffset = "-05:00",
                                            gmtTime = "13:50:44",
                                        ),
                                    ),
                                    packageCount = 2,
                                ),
                            ),
                        ),
                    ),
                ),
            )
        }
    }

    private fun <T> failResponse(error: UpsErrorResponse.Response.Error): FakeFailedCall<T> {
        return FakeFailedCall(
            errorBody = gson.toJson(
                UpsErrorResponse(
                    response = UpsErrorResponse.Response(
                        errors = listOf(error),
                    ),
                ),
            ),
        )
    }

    companion object {
        val PICKUP_COST = moneyOf(100, CurrencyUnit.GBP)
    }
}

fun Dimension.toUpsDimension(): UpsTrackResponse.TrackResponse.Shipment.Package.Dimension {
    return UpsTrackResponse.TrackResponse.Shipment.Package.Dimension(
        height = height,
        length = length,
        width = width,
        unitOfDimension = when (unit) {
            DistanceUnit.CENTIMETERS -> "CM"
            DistanceUnit.INCHES -> "IN"
            // else
            DistanceUnit.FEETS,
            DistanceUnit.MILLIMETERS,
            DistanceUnit.METERS,
            DistanceUnit.YEARDS,
            DistanceUnit.DISTANCE_UNIT_UNKNOWN,
            null,
            -> throw ApiException.unprocessableEntity("Unexpected dimension unit: $unit")
        },
    )
}

fun Weight.toUpsWeight(): UpsTrackResponse.TrackResponse.Shipment.Package.Weight {
    return UpsTrackResponse.TrackResponse.Shipment.Package.Weight(
        weight = weightValue,
        unitOfMeasurement = when (weightUnit) {
            MassUnit.KILOGRAMS -> "KGS"
            MassUnit.POUNDS -> "LBS"
            // else
            MassUnit.GRAMS,
            MassUnit.OUNCES,
            MassUnit.MASS_UNIT_UNKNOWN,
            null,
            -> throw ApiException.unprocessableEntity("Unexpected mass unit: $weightUnit")
        },
    )
}
