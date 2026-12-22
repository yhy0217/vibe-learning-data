package com.faire.vendor.sapient.api

import com.faire.common.test.ResettableFake
import com.faire.proto.sapient.SapientCreateTrackerRequestEntry
import com.faire.proto.sapient.SapientCreateTrackerResponse
import com.faire.proto.sapient.SapientError
import com.faire.retrofit.FakeCall
import com.google.gson.Gson
import jakarta.inject.Inject
import jakarta.inject.Singleton
import retrofit2.Call

private const val DEFAULT_SAPIENT_ERROR_MESSAGE = "Invalid Request"
private const val DEFAULT_SAPIENT_ERROR_CAUSE = "CreateShipmentsToTrackRequest"
private const val MAX_CREATE_TRACKER_REQUEST_SIZE = 1000
private const val MAX_CREATE_TRACKER_REQUEST_TRACKING_NUMBER_LENGTH = 50

/**
 * A fake implementation of the SapientServiceApi.
 * Tested against the real Sapient API to ensure compatibility for responses, errors and status codes.
 */
@Singleton
class FakeSapientServiceApi @Inject constructor() : SapientServiceApi, ResettableFake {
    private var nextCreateTrackerRequest: List<SapientCreateTrackerRequestEntry?>? = null
    private val gson = Gson()

    override fun reset() {
        nextCreateTrackerRequest = null
    }

    fun failNextCreateTrackerRequestWith(request: List<SapientCreateTrackerRequestEntry?>) {
        nextCreateTrackerRequest = request
    }

    override fun createTracker(
        request: List<SapientCreateTrackerRequestEntry>,
    ): Call<List<SapientCreateTrackerResponse>> {
        val overriddenRequest = nextCreateTrackerRequest ?: request

        val errors = mutableListOf<SapientError.Error>()

        if (overriddenRequest.isEmpty()) {
            return FakeCall.mockError(500) {
                val error = SapientError(
                    message = DEFAULT_SAPIENT_ERROR_MESSAGE,
                    errors = listOf(
                        SapientError.Error(
                            message = "At least one item is required.",
                            cause = DEFAULT_SAPIENT_ERROR_CAUSE,
                            errorCode = "E1004",
                        ),
                    ),
                )
                gson.toJson(error)
            }
        }

        if (overriddenRequest.size > MAX_CREATE_TRACKER_REQUEST_SIZE) {
            return FakeCall.mockError(400) {
                val error = SapientError(
                    message = DEFAULT_SAPIENT_ERROR_MESSAGE,
                    errors = listOf(
                        SapientError.Error(
                            message = "${overriddenRequest.size} items provided. "
                                + "The maximum number of items is 1000.",
                            cause = DEFAULT_SAPIENT_ERROR_CAUSE,
                            errorCode = "E1002",
                        ),
                    ),
                )
                gson.toJson(error)
            }
        }

        var trackingInfoGroup = Triple<String?, String?, String?>("", "", "")
        // Check for duplicate tracking number/carrier code/account number combinations
        if (overriddenRequest.groupingBy { entry ->
                trackingInfoGroup = Triple(entry?.trackingNumber, entry?.carrierCode, entry?.accountNumber)
                trackingInfoGroup
            }
                .eachCount()
                .any { it.value > 1 }
        ) {
            errors.add(
                SapientError.Error(
                    message = "Items contain duplicate tracking number/carrier code/account number combinations: "
                        + "${trackingInfoGroup.first}/${trackingInfoGroup.second}/${trackingInfoGroup.third}",
                    cause = DEFAULT_SAPIENT_ERROR_CAUSE,
                    errorCode = "E1002",
                ),
            )
        }

        val response = overriddenRequest.mapIndexed { index, entry ->
            if (entry == null) {
                return FakeCall.mockError(400) {
                    val error = SapientError(
                        message = DEFAULT_SAPIENT_ERROR_MESSAGE,
                        errors = listOf(
                            SapientError.Error(
                                message = "Items cannot be null.",
                                cause = DEFAULT_SAPIENT_ERROR_CAUSE,
                                errorCode = "E1002",
                            ),
                        ),
                    )
                    gson.toJson(error)
                }
            }

            if (entry.trackingNumber == null) {
                return FakeCall.mockError(400) {
                    val error = SapientError(
                        message = DEFAULT_SAPIENT_ERROR_MESSAGE,
                        errors = listOf(
                            SapientError.Error(
                                message = "The tracking number is required.",
                                cause = "[$index].TrackingNumber",
                                errorCode = "E1001",
                            ),
                        ),
                    )
                    gson.toJson(error)
                }
            }

            if (entry.trackingNumber!!.length > MAX_CREATE_TRACKER_REQUEST_TRACKING_NUMBER_LENGTH) {
                return FakeCall.mockError(400) {
                    val error = SapientError(
                        message = DEFAULT_SAPIENT_ERROR_MESSAGE,
                        errors = listOf(
                            SapientError.Error(
                                message = "The tracking number maximum length is 50 characters.",
                                cause = "[$index].TrackingNumber",
                                errorCode = "E1002",
                            ),
                        ),
                    )
                    gson.toJson(error)
                }
            }

            if (entry.carrierCode == null) {
                return FakeCall.mockError(400) {
                    val error = SapientError(
                        message = DEFAULT_SAPIENT_ERROR_MESSAGE,
                        errors = listOf(
                            SapientError.Error(
                                message = "The carrier code is required.",
                                cause = "[$index].CarrierCode",
                                errorCode = "E1001",
                            ),
                        ),
                    )
                    gson.toJson(error)
                }
            }

            SapientCreateTrackerResponse(
                trackingNumber = entry.trackingNumber,
                carrierCode = entry.carrierCode,
                shipmentId = "uuid",
            )
        }

        return FakeCall.mockSuccess { response }
    }
}
