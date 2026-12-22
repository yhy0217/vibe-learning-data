package com.faire.vendor.dhl

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.dhl.DhlErrorResponse
import com.faire.vendor.dhl.api.DhlApiException
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SHIPPING)
internal class DhlApiExceptionTest {
    @Test
    fun `fromDhlErrorResponse should construct errorCode and errorMessageData correctly`() {
        // Given
        val response = DhlErrorResponse(
            detail = "5005: The minimum pickup time window overlap for your " +
                "requested origin is a minimum of '90' minutes with a same day pickup " +
                "initiated latest by '14:30' today. Please note that couriers are " +
                "available for a pickup at the requested origin between '14:30' and " +
                "'16:30'. Times are based on the origin timezone.",
        )
        // When
        val exception = DhlApiException.fromDhlErrorResponse(response)

        // Then
        assertThat(exception.errorCode).isEqualTo("5005")
        assertThat(exception.errorMessageData?.errorCode).isEqualTo("5005")
        assertThat(exception.errorMessageData?.start).isEqualTo("14:30")
        assertThat(exception.errorMessageData?.end).isEqualTo("16:30")
    }
}
