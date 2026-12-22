package com.faire.shipments.kinesis.shipping_rate

import com.faire.common.toToken
import com.faire.core.inject.ActionScoper
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.interceptors.BrandOrderTokenScope
import com.faire.okhttp.FakeChain
import com.faire.shipments.kinesis.ShipmentsVendorLogKinesisRecorder
import com.faire.shipments.kinesis.ShipmentsVendorLogKinesisRecorder.ShipmentVendorLogRecord
import com.faire.shipments.kinesis.ShipmentsVendorNetworkInterceptor
import com.faire.shipments.metrics.CarrierVendorRequestMetric
import com.faire.shipments.shipping_rate.ForShippingRateDataCollection
import com.faire.shipping.TestShippingAppModule
import com.faire.vendor.amazon.FakeKinesisFirehoseClient
import com.faire.vendor.amazon.KinesisFirehoseClient
import com.google.gson.JsonParser
import com.google.inject.Key
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

@ExtendWith(TestMetricsExtension::class)
@TagProductArea(ProductArea.SHIPPING)
@MiskTest(startService = true)
internal class ShipmentsVendorNetworkInterceptorTest {
    @MiskTestModule
    private val module = TestShippingAppModule()

    @Inject
    private lateinit var kinesisFirehoseClient: FakeKinesisFirehoseClient

    @Inject
    private lateinit var brandOrderTokenScope: BrandOrderTokenScope

    @Inject
    private lateinit var shipmentsVendorNetworkInterceptor: ShipmentsVendorNetworkInterceptor

    @Inject
    private lateinit var shipmentsVendorLogKinesisRecorder: ShipmentsVendorLogKinesisRecorder

    @Inject
    private lateinit var actionScoper: ActionScoper

    private val expectedBrandToken = "12345"
    private val expectedRequestBaseUrl = "https://example.com/"
    private val expectedRequestUrl = "$expectedRequestBaseUrl/order"
    private val expectedResponseBody = """{"key": "value"}"""
    private val expectedResponseCode = 201
    private val forShippingRateDataCollectionKey = Key.get(
        Boolean::class.java,
        ForShippingRateDataCollection::class.java,
    )

    @Test
    fun `GET request is intercepted and logged`() {
        val request = Request.Builder()
            .url(expectedRequestUrl.toHttpUrl())
            .get()
            .build()

        intercept(request)

        val records = getShipmentVendorLogRecords()
        with(records.last()) {
            assertThat(brandOrderToken).isEqualTo(expectedBrandToken)
            assertThat(requestJson).isEqualTo(null)
            assertThat(requestMethod).isEqualTo(request.method)
            assertThat(requestBaseUrl).isEqualTo(expectedRequestBaseUrl)
            assertThat(requestUrl).isEqualTo(expectedRequestUrl)
            assertThat(responseJson).isEqualTo(expectedResponseBody)
            assertThat(responseCode).isEqualTo(expectedResponseCode)
        }
    }

    @Test
    fun `POST request with JSON body is intercepted and logged`() {
        val requestBody = """{"order": "12345"}"""
        assertPostRequestBody(
            body = requestBody.toRequestBody("application/json".toMediaType()),
            expectedRequestJson = requestBody,
        )
    }

    @Test
    fun `POST request with url encoded form body is intercepted and logged`() {
        val requestBody = "carrier=UPS&service=Priority"
        assertPostRequestBody(
            body = requestBody.toRequestBody("application/x-www-form-urlencoded".toMediaType()),
            expectedRequestJson = """{"carrier": "UPS","service": "Priority"}""",
        )
    }

    @Test
    fun `when request is @ForShippingRateDataCollection, intercepted request is not logged`() {
        val requestBody = """{"order": "12345"}"""
        val request = Request.Builder()
            .url(expectedRequestUrl.toHttpUrl())
            .method("POST", requestBody.toRequestBody("application/json".toMediaType()))
            .build()

        actionScoper.with(mapOf(forShippingRateDataCollectionKey to true)) {
            intercept(request)
        }

        assertThat(getShipmentVendorLogRecords()).isEmpty()
    }

    @Test
    fun `records the carrier vendor request metric with the request host and status code`() {
        val request = Request.Builder()
            .url(expectedRequestUrl.toHttpUrl())
            .get()
            .build()

        intercept(request)

        assertThatMetric(CarrierVendorRequestMetric)
            .withLabels(
                CarrierVendorRequestMetric.Labels.TARGET_HOST withValue "example.com",
                CarrierVendorRequestMetric.Labels.HTTP_STATUS_CODE withValue expectedResponseCode,
            )
            .hasCountOf(1)
    }

    @Test
    fun `records the carrier vendor request metric with a 5xx status code`() {
        val request = Request.Builder()
            .url(expectedRequestUrl.toHttpUrl())
            .get()
            .build()

        intercept(request, responseCode = 503)

        assertThatMetric(CarrierVendorRequestMetric)
            .withLabels(
                CarrierVendorRequestMetric.Labels.TARGET_HOST withValue "example.com",
                CarrierVendorRequestMetric.Labels.HTTP_STATUS_CODE withValue 503,
            )
            .hasCountOf(1)
    }

    @Test
    fun `metric is still recorded when request is @ForShippingRateDataCollection`() {
        val request = Request.Builder()
            .url(expectedRequestUrl.toHttpUrl())
            .get()
            .build()

        actionScoper.with(mapOf(forShippingRateDataCollectionKey to true)) {
            intercept(request)
        }

        assertThatMetric(CarrierVendorRequestMetric)
            .withLabels(
                CarrierVendorRequestMetric.Labels.TARGET_HOST withValue "example.com",
                CarrierVendorRequestMetric.Labels.HTTP_STATUS_CODE withValue expectedResponseCode,
            )
            .hasCountOf(1)
    }

    private fun getResponse(request: Request, responseCode: Int): Response {
        return Response.Builder()
            .request(request)
            .code(responseCode)
            .body(expectedResponseBody.toResponseBody("application/json".toMediaType()))
            .protocol(Protocol.HTTP_2)
            .message("http-message")
            .build()
    }

    private fun intercept(request: Request, responseCode: Int = expectedResponseCode) {
        val response = getResponse(request, responseCode)
        val chain = FakeChain(request, response)

        brandOrderTokenScope.withBrandOrderToken(expectedBrandToken.toToken()) {
            shipmentsVendorNetworkInterceptor.intercept(chain)
        }
    }

    private fun assertPostRequestBody(body: RequestBody, expectedRequestJson: String) {
        val request = Request.Builder()
            .url(expectedRequestUrl.toHttpUrl())
            .method("POST", body)
            .build()

        intercept(request)

        val records = getShipmentVendorLogRecords()
        with(records.last()) {
            assertThat(brandOrderToken).isEqualTo(expectedBrandToken)
            assertThat(JsonParser.parseString(requestJson)).isEqualTo(JsonParser.parseString(expectedRequestJson))
            assertThat(requestMethod).isEqualTo(request.method)
            assertThat(requestBaseUrl).isEqualTo(expectedRequestBaseUrl)
            assertThat(requestUrl).isEqualTo(expectedRequestUrl)
            assertThat(responseJson).isEqualTo(expectedResponseBody)
            assertThat(responseCode).isEqualTo(expectedResponseCode)
        }
    }

    private fun getShipmentVendorLogRecords(): List<ShipmentVendorLogRecord> {
        shipmentsVendorLogKinesisRecorder.flush()
        return kinesisFirehoseClient.getRecords(
            stream = KinesisFirehoseClient.SHIPMENTS_VENDOR_LOG,
        ) as List<ShipmentVendorLogRecord>
    }
}
