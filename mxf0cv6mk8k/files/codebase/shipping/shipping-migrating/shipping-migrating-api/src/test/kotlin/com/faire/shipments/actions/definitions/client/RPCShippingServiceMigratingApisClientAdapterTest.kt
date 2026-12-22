package com.faire.shipments.actions.definitions.client

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.deadline.DeadlineProvider
import com.faire.deadline.GrpcTimeoutUtil
import com.faire.shipping.proto.GetShippingEstimatesRequest
import com.faire.shipping.proto.GrpcShippingRPCServiceApisClient
import com.squareup.wire.GrpcClient
import io.mockk.mockk
import okhttp3.Request
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import java.io.IOException
import java.time.Duration

@TagProductArea(ProductArea.SHIPPING)
internal class RPCShippingServiceMigratingApisClientAdapterTest {
    private val sentRequests = mutableListOf<Request>()
    private val adapter = RPCShippingServiceMigratingApisClientAdapter(
        shippingRPCServiceApisClient = GrpcShippingRPCServiceApisClient(
            GrpcClient.Builder()
                .callFactory { request ->
                    sentRequests += request
                    throw IOException(REQUEST_CAPTURED)
                }
                .baseUrl(BASE_URL)
                .build(),
        ),
        settings = mockk(),
    )

    @Test
    fun `getShippingEstimates sends the timeout as the gRPC timeout header`() {
        assertThatThrownBy { adapter.getShippingEstimates(GetShippingEstimatesRequest(), timeout = TIMEOUT) }
            .hasMessage(REQUEST_CAPTURED)

        assertThat(sentGrpcTimeouts()).containsExactly(TIMEOUT)
    }

    @Test
    fun `getShippingEstimates without a timeout sends no gRPC timeout header`() {
        assertThatThrownBy { adapter.getShippingEstimates(GetShippingEstimatesRequest()) }
            .hasMessage(REQUEST_CAPTURED)

        assertThat(sentGrpcTimeouts()).isEmpty()
    }

    private fun sentGrpcTimeouts(): List<Duration?> = sentRequests
        .single()
        .headers(DeadlineProvider.TIMEOUT_OVERRIDE_HEADER_NAME)
        .map { GrpcTimeoutUtil.parse(it) }
}

private const val BASE_URL = "http://shipping.test"
private const val REQUEST_CAPTURED = "request captured"
private val TIMEOUT: Duration = Duration.ofSeconds(10)
