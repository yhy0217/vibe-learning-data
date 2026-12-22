package com.faire.shipping.backfills.easypost_rates

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shipments.service.ShippingServiceException
import com.faire.vendor.easypost.service.EasyPostShipmentServiceException
import org.assertj.core.api.Assertions.assertThat
import org.eclipse.jetty.http.HttpStatus
import org.junit.jupiter.api.Test
import java.net.SocketTimeoutException

@TagProductArea(ProductArea.SHIPPING)
internal class BoEasyPostRateFailureTest {
    @Test
    fun `treats timeouts as retryable errors`() {
        assertThat(BoEasyPostRateFailure.status(SocketTimeoutException("easypost")))
            .isEqualTo(BoEasyPostRateFailure.ERROR)
    }

    @Test
    fun `treats missing addresses and empty quotes as skipped`() {
        assertThat(BoEasyPostRateFailure.status(IllegalStateException("Ship-from address not found")))
            .isEqualTo(BoEasyPostRateFailure.SKIPPED)
        assertThat(BoEasyPostRateFailure.status(IllegalArgumentException("EasyPost returned no rates")))
            .isEqualTo(BoEasyPostRateFailure.SKIPPED)
    }

    @Test
    fun `treats a wrapped missing address as skipped`() {
        assertThat(
            BoEasyPostRateFailure.status(
                RuntimeException("quote failed", IllegalStateException("Ship-from address not found")),
            ),
        ).isEqualTo(BoEasyPostRateFailure.SKIPPED)
    }

    @Test
    fun `retries EasyPost 5xx and skips EasyPost 4xx`() {
        assertThat(
            BoEasyPostRateFailure.status(
                EasyPostShipmentServiceException(EasyPostShipmentServiceException.Type.CARRIER_UNAVAILABLE),
            ),
        ).isEqualTo(BoEasyPostRateFailure.ERROR)
        assertThat(
            BoEasyPostRateFailure.status(
                EasyPostShipmentServiceException(
                    EasyPostShipmentServiceException.Type.ADDRESS_VERIFY_ADDRESS_NOT_FOUND,
                ),
            ),
        ).isEqualTo(BoEasyPostRateFailure.SKIPPED)
    }

    @Test
    fun `classifies remapped ShippingServiceException by HTTP status`() {
        assertThat(
            BoEasyPostRateFailure.status(
                ShippingServiceException(
                    type = ShippingServiceException.Type.VENDOR_ERROR_DISPLAY_MESSAGE,
                    httpStatus = HttpStatus.Code.SERVICE_UNAVAILABLE,
                ),
            ),
        ).isEqualTo(BoEasyPostRateFailure.ERROR)
        assertThat(
            BoEasyPostRateFailure.status(
                ShippingServiceException(
                    type = ShippingServiceException.Type.VENDOR_ERROR_DISPLAY_MESSAGE,
                    httpStatus = HttpStatus.Code.BAD_REQUEST,
                ),
            ),
        ).isEqualTo(BoEasyPostRateFailure.SKIPPED)
        assertThat(
            BoEasyPostRateFailure.status(
                ShippingServiceException(
                    type = ShippingServiceException.Type.VENDOR_ERROR_DISPLAY_MESSAGE,
                    httpStatus = HttpStatus.Code.TOO_MANY_REQUESTS,
                ),
            ),
        ).isEqualTo(BoEasyPostRateFailure.ERROR)
    }
}
