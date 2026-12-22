package com.faire.vendor.dhl.api

import com.faire.common.test.ResettableFake
import com.faire.proto.dhl.DhlAddressValidateResponse
import com.faire.proto.dhl.DhlCreatePickupRequest
import com.faire.proto.dhl.DhlCreatePickupResponse
import com.faire.proto.dhl.DhlErrorResponse
import com.faire.proto.dhl.DhlTrackShipmentResponse
import com.faire.proto.dhl.DhlUploadImageRequest
import com.faire.retrofit.FakeCall
import com.faire.retrofit.FakeFailedCall
import com.google.gson.Gson
import retrofit2.Call

private const val FAKE_TRACKING_CODE = "9356579890"
private const val PRODUCT_CODE_ECONOMY_SELECT = "H"
private val pickupConfirmationNumbers = listOf("8585376DHL2")

internal class FakeDhlServiceApi : DhlServiceApi, ResettableFake {
    private val gson = Gson()
    private var createPickupError: DhlErrorResponse? = null
    private var uploadImageError: DhlErrorResponse? = null
    private var shouldReturnEmptyResponse = false

    var lastUploadImageRequest: DhlUploadImageRequest? = null
    var lastCreatePickupRequest: DhlCreatePickupRequest? = null

    override fun reset() {
        createPickupError = null
        uploadImageError = null
        shouldReturnEmptyResponse = false
        lastUploadImageRequest = null
        lastCreatePickupRequest = null
    }

    fun failNextCreatePickupWithEmptyResponse() {
        shouldReturnEmptyResponse = true
    }

    fun failNextCreatePickup(error: DhlErrorResponse) {
        createPickupError = error
    }

    fun failNextUploadImage(error: DhlErrorResponse) {
        uploadImageError = error
    }

    override fun createPickup(request: DhlCreatePickupRequest): Call<DhlCreatePickupResponse> {
        lastCreatePickupRequest = request
        if (createPickupError != null) {
            val errorBody = gson.toJson(createPickupError!!)
            createPickupError = null
            return FakeFailedCall(
                errorBody = errorBody,
            )
        }

        val errors = mutableListOf<String>()

        // Package dimensions need to have 3 decimals at max
        request.shipmentDetails.forEachIndexed { i, detail ->
            detail.packages.forEachIndexed { j, pack ->
                if (pack.dimensions != null) {
                    with(pack.dimensions!!) {
                        if (length != null && (length!! * 1000) % 1 != 0f) {
                            errors += "#/shipmentDetails/$i/packages/$j/dimensions/length: $length is not a multiple of 0.001"
                        }
                        if (width != null && (width!! * 1000) % 1 != 0f) {
                            errors += "#/shipmentDetails/$i/packages/$j/dimensions/width: $width is not a multiple of 0.001"
                        }
                        if (height != null && (height!! * 1000) % 1 != 0f) {
                            errors += "#/shipmentDetails/$i/packages/$j/dimensions/height: $height is not a multiple of 0.001"
                        }
                    }
                }
            }
        }

        if (errors.isNotEmpty()) {
            return FakeFailedCall(
                errorBody = gson.toJson(
                    DhlErrorResponse(
                        detail = "Multiple problems found, see Additional Details",
                        instance = "/expressapi/pickups",
                        message = "Unprocessable Entity",
                        status = "422",
                        title = "Validation error",
                        additionalDetails = errors,
                    ),
                ),
            )
        }

        return if (shouldReturnEmptyResponse) {
            shouldReturnEmptyResponse = false
            FakeCall(
                response = DhlCreatePickupResponse(),
            )
        } else {
            FakeCall(
                response = DhlCreatePickupResponse(
                    dispatchConfirmationNumbers = pickupConfirmationNumbers,
                ),
            )
        }
    }

    override fun cancelPickup(
        dispatchConfirmationNumber: String,
        requestorName: String,
        reason: String,
    ): Call<DhlErrorResponse> {
        return FakeCall(
            response = DhlErrorResponse(
                instance = dispatchConfirmationNumber,
                message = "Successfully cancelled",
            ),
        )
    }

    override fun validateAddress(
        type: String,
        countryCode: String,
        postalCode: String,
    ): Call<DhlAddressValidateResponse> {
        val dhlAddress = DhlAddressValidateResponse.Address(
            countryCode = countryCode,
            postalCode = postalCode,
            cityName = "Amsterdam",
        )
        return FakeCall(
            response = DhlAddressValidateResponse(
                address = listOf(dhlAddress),
            ),
        )
    }

    override fun uploadImage(
        shipmentTrackingNumber: String,
        request: DhlUploadImageRequest,
    ): Call<Unit> {
        lastUploadImageRequest = request
        if (uploadImageError != null) {
            val errorBody = gson.toJson(uploadImageError!!)
            uploadImageError = null
            return FakeFailedCall(
                errorBody = errorBody,
            )
        }
        return FakeCall(
            response = null,
        )
    }

    override fun trackShipment(
        shipmentTrackingNumber: String,
        trackingView: String?,
        levelOfDetail: String?,
    ): Call<DhlTrackShipmentResponse> {
        return FakeCall(
            response = DhlTrackShipmentResponse(
                shipments = listOf(
                    DhlTrackShipmentResponse.DhlShipment(
                        shipmentTrackingNumber = FAKE_TRACKING_CODE,
                        productCode = PRODUCT_CODE_ECONOMY_SELECT,
                    ),
                ),

            ),
        )
    }
}
