package com.faire.shipping.fulfillment.service.shipbob

import com.faire.common.fromJsonSafe
import com.faire.core.retrofit.RetrofitResult
import com.faire.core.retrofit.safeExecute
import com.faire.shipping.fulfillment.service.FulfillmentVendorClientException
import com.faire.vendor.shipbob.models.ShipbobApiError
import com.faire.vendor.shipbob.models.ShipbobJsonError
import com.google.gson.Gson
import org.eclipse.jetty.http.HttpStatus
import retrofit2.Call

internal object ShipbobRetrofitErrors {
    fun RetrofitResult<*, *>.isUnprocessableEntity(): Boolean {
        return response?.code() == HttpStatus.UNPROCESSABLE_ENTITY_422
    }

    fun isExistingOrderReferenceIdError(result: RetrofitResult<*, String>): Boolean {
        if (!result.isUnprocessableEntity()) {
            return false
        }
        return result.failure?.contains(EXISTING_ORDER_REFERENCE_ID_ERROR) == true
    }

    fun isReceivingTrackingTemporarilyUnavailableError(result: RetrofitResult<*, String>): Boolean {
        if (isReceivingOrderTemporarilyUnavailableError(result)) {
            return true
        }
        val code = result.response?.code() ?: return true
        return HttpStatus.isServerError(code)
    }

    fun isReceivingCancelRejectedError(result: RetrofitResult<*, String>): Boolean = result.isUnprocessableEntity()

    fun isReceivingLabelsNotReadyError(result: RetrofitResult<*, String>): Boolean {
        if (result.response?.code() != HttpStatus.BAD_REQUEST_400) {
            return false
        }
        return result.failure?.contains(RECEIVING_LABELS_NOT_READY_ERROR) == true
    }

    fun isReceivingOrderRejectedError(result: RetrofitResult<*, String>): Boolean {
        val code = result.response?.code() ?: return false
        return HttpStatus.isClientError(code) &&
            code != HttpStatus.TOO_MANY_REQUESTS_429 &&
            code !in RECEIVING_ORDER_TEMPORARY_ERROR_CODES
    }

    fun isReceivingOrderTemporarilyUnavailableError(result: RetrofitResult<*, String>): Boolean =
        result.response?.code() in RECEIVING_ORDER_TEMPORARY_ERROR_CODES

    fun isLotProductRestockReturnPreferencesError(
        result: RetrofitResult<*, String>,
        gson: Gson,
    ): Boolean {
        if (!result.isUnprocessableEntity()) {
            return false
        }
        val jsonError = result.failure?.let { gson.fromJsonSafe<ShipbobJsonError>(it) } ?: return false
        return jsonError.toApiErrors().any { it is ShipbobApiError.LotProductRestockReturnPreferences }
    }

    private const val EXISTING_ORDER_REFERENCE_ID_ERROR = "Cannot insert order with existing ReferenceId"
    private const val RECEIVING_LABELS_NOT_READY_ERROR = "Box labels are not available for this receiving order yet"
    private val RECEIVING_ORDER_TEMPORARY_ERROR_CODES = setOf(
        HttpStatus.UNAUTHORIZED_401,
        HttpStatus.REQUEST_TIMEOUT_408,
        HttpStatus.SERVICE_UNAVAILABLE_503,
    )
}

internal fun <T> Call<T>.safeExecuteOrThrowFulfillmentError(gson: Gson): T {
    return safeExecute().getOrThrowFulfillmentError(gson)
}

internal fun <T> RetrofitResult<T, String>.getOrThrowFulfillmentError(gson: Gson): T {
    if (isSuccess()) {
        return success!!
    }

    if (response?.code() == HttpStatus.TOO_MANY_REQUESTS_429) {
        throw FulfillmentVendorClientException.RateLimited()
    }

    val jsonError = failure?.let { gson.fromJsonSafe<ShipbobJsonError>(it) }
        ?: error(this)

    val errors = jsonError.toApiErrors()
    val firstError = errors.firstOrNull()
    if (firstError != null) {
        when (firstError) {
            is ShipbobApiError.SkusInUse -> throw FulfillmentVendorClientException.ProductAlreadyExists(firstError.skus)
            is ShipbobApiError.VariantHasInventory -> throw FulfillmentVendorClientException.VariantHasInventory(firstError.message)
            is ShipbobApiError.DuplicateVariantNames -> throw FulfillmentVendorClientException.DuplicateVariantNames(firstError.message)
            is ShipbobApiError.LotProductRestockReturnPreferences -> throw FulfillmentVendorClientException.Unknown(firstError.message)
            is ShipbobApiError.UnknownError -> throw FulfillmentVendorClientException.Unknown(firstError.message)
        }
    }

    error(this)
}
