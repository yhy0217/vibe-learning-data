package com.faire.shipping.fulfillment.service.shipbob

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.retrofit.RetrofitResult
import com.faire.vendor.shipbob.ShipbobGson
import com.faire.vendor.shipbob.models.ShipbobJsonError
import okhttp3.ResponseBody.Companion.toResponseBody
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import retrofit2.Response

private val LOT_PRODUCT_RESTOCK_ERROR_JSON = """
    {
      "title": "One or more validation errors occurred.",
      "status": 422,
      "failed_validations": [
        {
          "property_name": "variants[0].return_preferences",
          "error_message": "${ShipbobJsonError.LOT_PRODUCT_RESTOCK_RETURN_PREFERENCES_ERROR_MESSAGE}"
        }
      ]
    }
""".trimIndent()

@TagProductArea(ProductArea.SHIPBOB)
internal class ShipbobRetrofitErrorsTest {

    private val gson = ShipbobGson.create()

    @Test
    fun `isExistingOrderReferenceIdError returns true for duplicate ReferenceId 422`() {
        val result = RetrofitResult<Any, String>(
            response = Response.error(422, "Cannot insert order with existing ReferenceId".toResponseBody()),
            failure = "Cannot insert order with existing ReferenceId",
        )

        assertThat(ShipbobRetrofitErrors.isExistingOrderReferenceIdError(result)).isTrue()
    }

    @Test
    fun `isExistingOrderReferenceIdError returns false for other 422 errors`() {
        val result = RetrofitResult<Any, String>(
            response = Response.error(422, "Some other validation error".toResponseBody()),
            failure = "Some other validation error",
        )

        assertThat(ShipbobRetrofitErrors.isExistingOrderReferenceIdError(result)).isFalse()
    }

    @Test
    fun `isLotProductRestockReturnPreferencesError returns true for lot-product restock 422`() {
        val result = RetrofitResult<Any, String>(
            response = Response.error(422, LOT_PRODUCT_RESTOCK_ERROR_JSON.toResponseBody()),
            failure = LOT_PRODUCT_RESTOCK_ERROR_JSON,
        )

        assertThat(
            ShipbobRetrofitErrors.isLotProductRestockReturnPreferencesError(result, gson),
        ).isTrue()
    }

    @Test
    fun `isLotProductRestockReturnPreferencesError returns false for unrelated 422`() {
        val result = RetrofitResult<Any, String>(
            response = Response.error(422, "Some other validation error".toResponseBody()),
            failure = "Some other validation error",
        )

        assertThat(
            ShipbobRetrofitErrors.isLotProductRestockReturnPreferencesError(result, gson),
        ).isFalse()
    }

    @Test
    fun `isReceivingOrderRejectedError returns true for client errors ShipBob will not accept on a retry`() {
        val statuses = listOf(400, 403, 404, 409, 422)

        assertThat(statuses.filter { ShipbobRetrofitErrors.isReceivingOrderRejectedError(resultWithStatus(it)) })
            .containsExactly(400, 403, 404, 409, 422)
    }

    @Test
    fun `isReceivingOrderRejectedError returns false for rate limits, temporary errors, server errors and no response`() {
        val statuses = listOf(401, 408, 429, 500, 502, 503, 504)

        assertThat(statuses).noneMatch { ShipbobRetrofitErrors.isReceivingOrderRejectedError(resultWithStatus(it)) }
        assertThat(ShipbobRetrofitErrors.isReceivingOrderRejectedError(resultWithoutResponse())).isFalse()
    }

    @Test
    fun `isReceivingOrderTemporarilyUnavailableError returns true only for 401, 408 and 503`() {
        val statuses = listOf(400, 401, 403, 404, 408, 422, 429, 500, 502, 503, 504)

        assertThat(statuses.filter { ShipbobRetrofitErrors.isReceivingOrderTemporarilyUnavailableError(resultWithStatus(it)) })
            .containsExactly(401, 408, 503)
        assertThat(ShipbobRetrofitErrors.isReceivingOrderTemporarilyUnavailableError(resultWithoutResponse())).isFalse()
    }

    @Test
    fun `isReceivingTrackingTemporarilyUnavailableError adds every server error and no response to the shared temporary statuses`() {
        val statuses = listOf(400, 401, 403, 404, 408, 422, 429, 500, 502, 503, 504)

        assertThat(statuses.filter { ShipbobRetrofitErrors.isReceivingTrackingTemporarilyUnavailableError(resultWithStatus(it)) })
            .containsExactly(401, 408, 500, 502, 503, 504)
        assertThat(ShipbobRetrofitErrors.isReceivingTrackingTemporarilyUnavailableError(resultWithoutResponse())).isTrue()
    }

    private fun resultWithStatus(status: Int): RetrofitResult<Any, String> =
        RetrofitResult(response = Response.error(status, "error".toResponseBody()), failure = "error")

    private fun resultWithoutResponse(): RetrofitResult<Any, String> =
        RetrofitResult(response = null, failure = "connect timed out")
}
