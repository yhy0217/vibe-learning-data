package com.faire.vendor.sapient

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.sapient.SapientCreateTrackerRequestEntry
import com.faire.proto.sapient.SapientError
import com.faire.vendor.sapient.api.FakeSapientServiceApi
import com.google.gson.Gson
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val TRACKING_NUMBER = "1234567890"
private const val CARRIER_CODE = "RM"

@TagProductArea(ProductArea.SAPIENT)
internal class FakeSapientServiceApiTest {
    private val sapientServiceApi = FakeSapientServiceApi()
    private val gson = Gson()

    @Test
    fun `can create tracker with valid tracking number and carrier code`() {
        val request = listOf(
            SapientCreateTrackerRequestEntry(
                trackingNumber = TRACKING_NUMBER,
                carrierCode = CARRIER_CODE,
            ),
        )

        val response = sapientServiceApi.createTracker(request).execute()

        assertThat(response.isSuccessful).isTrue()
        assertThat(response.code()).isEqualTo(200)
        with(response.body()!!.single()) {
            assertThat(trackingNumber).isEqualTo(TRACKING_NUMBER)
            assertThat(carrierCode).isEqualTo(CARRIER_CODE)
            assertThat(shipmentId).isNotNull()
        }
    }

    @Test
    fun `fail to create tracker with empty request`() {
        assertInvalidRequest(
            request = listOf(),
            expectedStatus = 500,
            expectedError = "At least one item is required.",
        )
    }

    @Test
    fun `fail to create tracker without a tracking number`() {
        assertInvalidRequest(
            request = listOf(SapientCreateTrackerRequestEntry(carrierCode = CARRIER_CODE)),
            expectedStatus = 400,
            expectedError = "The tracking number is required.",
        )
    }

    @Test
    fun `fail to create tracker without a carrier code`() {
        assertInvalidRequest(
            request = listOf(SapientCreateTrackerRequestEntry(trackingNumber = TRACKING_NUMBER)),
            expectedStatus = 400,
            expectedError = "The carrier code is required.",
        )
    }

    private fun assertInvalidRequest(
        request: List<SapientCreateTrackerRequestEntry>,
        expectedStatus: Int,
        expectedError: String,
    ) {
        val response = sapientServiceApi.createTracker(request).execute()

        assertThat(response.isSuccessful).isFalse()
        assertThat(response.code()).isEqualTo(expectedStatus)
        with(gson.fromJson(response.errorBody()!!.string(), SapientError::class.java)) {
            assertThat(message).isEqualTo("Invalid Request")
            assertThat(errors.single().message).isEqualTo(expectedError)
        }
    }
}
