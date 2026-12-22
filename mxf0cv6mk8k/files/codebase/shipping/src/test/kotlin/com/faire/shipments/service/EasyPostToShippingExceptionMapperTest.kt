package com.faire.shipments.service

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.vendor.easypost.service.EasyPostShipmentServiceException
import org.assertj.core.api.Assertions.assertThat
import org.eclipse.jetty.http.HttpStatus
import org.junit.jupiter.api.Test

private const val DEBUG_MESSAGE = "easyPostCode=EASYPOST.UNMAPPED; easyPostMessage=Unexpected carrier failure"

@TagProductArea(ProductArea.SHIPPING)
internal class EasyPostToShippingExceptionMapperTest {
    @Test
    fun `maps rate mismatch to refetch rates action`() {
        val localizedMessage = EasyPostShipmentServiceException.Type.RATE_MISMATCH.localizedMessage()
        val easyPostException = EasyPostShipmentServiceException(
            type = EasyPostShipmentServiceException.Type.RATE_MISMATCH,
            localizedMessage = localizedMessage,
            debugMessage = DEBUG_MESSAGE,
            httpStatus = HttpStatus.Code.UNPROCESSABLE_ENTITY,
        )

        val shippingException = EasyPostToShippingExceptionMapper.toShippingServiceException(easyPostException)

        with(shippingException) {
            assertThat(type).isEqualTo(ShippingServiceException.Type.VENDOR_ERROR_REFETCH_RATES)
            assertThat(this.localizedMessage).isEqualTo(localizedMessage)
            assertThat(debugMessage).isEqualTo(DEBUG_MESSAGE)
            assertThat(httpStatus).isEqualTo(HttpStatus.Code.UNPROCESSABLE_ENTITY)
        }
    }

    @Test
    fun `maps non-rate mismatch to display message action`() {
        val localizedMessage = EasyPostShipmentServiceException.Type.PARAMETERS_INVALID.localizedMessage()
        val easyPostException = EasyPostShipmentServiceException(
            type = EasyPostShipmentServiceException.Type.PARAMETERS_INVALID,
            localizedMessage = localizedMessage,
            debugMessage = DEBUG_MESSAGE,
            httpStatus = HttpStatus.Code.UNPROCESSABLE_ENTITY,
        )

        val shippingException = EasyPostToShippingExceptionMapper.toShippingServiceException(easyPostException)

        with(shippingException) {
            assertThat(type).isEqualTo(ShippingServiceException.Type.VENDOR_ERROR_DISPLAY_MESSAGE)
            assertThat(this.localizedMessage).isEqualTo(localizedMessage)
            assertThat(debugMessage).isEqualTo(DEBUG_MESSAGE)
            assertThat(httpStatus).isEqualTo(HttpStatus.Code.UNPROCESSABLE_ENTITY)
        }
    }

    @Test
    fun `preserves service unavailable status for carrier unavailable`() {
        val localizedMessage = EasyPostShipmentServiceException.Type.CARRIER_UNAVAILABLE.localizedMessage()
        val easyPostException = EasyPostShipmentServiceException(
            type = EasyPostShipmentServiceException.Type.CARRIER_UNAVAILABLE,
            localizedMessage = localizedMessage,
            debugMessage = DEBUG_MESSAGE,
        )

        val shippingException = EasyPostToShippingExceptionMapper.toShippingServiceException(easyPostException)

        with(shippingException) {
            assertThat(type).isEqualTo(ShippingServiceException.Type.VENDOR_ERROR_DISPLAY_MESSAGE)
            assertThat(this.localizedMessage).isEqualTo(localizedMessage)
            assertThat(debugMessage).isEqualTo(DEBUG_MESSAGE)
            assertThat(httpStatus).isEqualTo(HttpStatus.Code.SERVICE_UNAVAILABLE)
        }
    }

    @Test
    fun `preserves EasyPost HTTP status for unknown errors`() {
        val localizedMessage = EasyPostShipmentServiceException.Type.UNKNOWN.localizedMessage()
        val easyPostException = EasyPostShipmentServiceException(
            type = EasyPostShipmentServiceException.Type.UNKNOWN,
            localizedMessage = localizedMessage,
            debugMessage = DEBUG_MESSAGE,
            httpStatus = HttpStatus.Code.UNPROCESSABLE_ENTITY,
        )

        val shippingException = EasyPostToShippingExceptionMapper.toShippingServiceException(easyPostException)

        with(shippingException) {
            assertThat(type).isEqualTo(ShippingServiceException.Type.VENDOR_ERROR_DISPLAY_MESSAGE)
            assertThat(this.localizedMessage).isEqualTo(localizedMessage)
            assertThat(debugMessage).isEqualTo(DEBUG_MESSAGE)
            assertThat(httpStatus).isEqualTo(HttpStatus.Code.UNPROCESSABLE_ENTITY)
        }
    }
}
