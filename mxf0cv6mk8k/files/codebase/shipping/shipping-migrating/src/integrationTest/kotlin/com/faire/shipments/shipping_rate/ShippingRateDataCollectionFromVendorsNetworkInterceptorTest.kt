package com.faire.shipments.shipping_rate

import com.faire.common.toToken
import com.faire.core.inject.ActionScoper
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.interceptors.BrandOrderTokenScope
import com.faire.okhttp.FakeChain
import com.faire.settings.SettingsMutator
import com.faire.settings.ShipmentSetting
import com.faire.shipments.kinesis.ShippingRateKinesisRecorder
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

@TagProductArea(ProductArea.SHIPPING)
@MiskTest(startService = true)
internal class ShippingRateDataCollectionFromVendorsNetworkInterceptorTest {
    @MiskTestModule
    private val module = TestShippingAppModule(installEmptyHttpServletRequestTransformer = true)

    @Inject
    private lateinit var kinesisFirehoseClient: FakeKinesisFirehoseClient

    @Inject
    private lateinit var brandOrderTokenScope: BrandOrderTokenScope

    @Inject
    private lateinit var shippingRateDataCollectionFromVendorsNetworkInterceptor: ShippingRateDataCollectionFromVendorsNetworkInterceptor

    @Inject
    private lateinit var shippingRateKinesisRecorder: ShippingRateKinesisRecorder

    @Inject
    private lateinit var actionScoper: ActionScoper

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private val expectedBrandToken = "b_12345"
    private val expectedRequestUrl = "https://example.com/order"
    private val expectedResponseBody = """{"key": "value"}"""
    private val expectedResponseCode = 201
    private val forShippingRateDataCollectionKey = Key.get(
        Boolean::class.java,
        ForShippingRateDataCollection::class.java,
    )

    @Test
    fun `when request not @ForShippingRateDataCollection is intercepted then nothing is recorded`() {
        val requestBodyString = """{"order": "o_12345"}"""
        val requestBody = requestBodyString.toRequestBody("application/json".toMediaType())

        interceptPostRequest(requestBody)

        actionScoper.with(mapOf()) { interceptPostRequest(requestBody) }

        actionScoper.with(mapOf(forShippingRateDataCollectionKey to false)) { interceptPostRequest(requestBody) }

        assertThat(getShippingRateRecord()).isEmpty()
    }

    @Test
    fun `GET request is intercepted and logged`() {
        val request = Request.Builder()
            .url(expectedRequestUrl.toHttpUrl())
            .get()
            .build()

        interceptRequestForRateDataCollection(request)

        assertShippingRateIsRecorded("GET", null)
    }

    @Test
    fun `POST request with url encoded form body is intercepted and logged`() {
        val requestBody = "carrier=UPS&service=Priority"
        val request = makePostRequest(requestBody.toRequestBody("application/x-www-form-urlencoded".toMediaType()))

        interceptRequestForRateDataCollection(request)

        assertShippingRateIsRecorded(
            expectedRequestMethod = "POST",
            expectedRequestJson = """{"carrier": "UPS","service": "Priority"}""",
        )
    }

    @Test
    fun `when request @ForShippingRateDataCollection intercepted, then shipping rate is recorded`() {
        val requestBody = """{"order": "o_12345"}"""
        val request = makePostRequest(requestBody.toRequestBody("application/json".toMediaType()))

        interceptRequestForRateDataCollection(request)

        assertShippingRateIsRecorded("POST", requestBody)
    }

    @Test
    fun `when shipping rates data collection is disabled, shipping rate is not recorded`() {
        settingsMutator.writeSingleValue(ShipmentSetting.ENABLE_SHIPPING_RATES_DATA_COLLECTION, false)
        val requestBody = """{"order": "o_12345"}"""
        val request = makePostRequest(requestBody.toRequestBody("application/json".toMediaType()))

        interceptRequestForRateDataCollection(request)

        assertThat(getShippingRateRecord()).isEmpty()
    }

    private fun interceptRequestForRateDataCollection(request: Request) {
        val response = getResponse(request)
        val chain = FakeChain(request, response)

        brandOrderTokenScope.withBrandOrderToken(expectedBrandToken.toToken()) {
            actionScoper.with(mapOf(forShippingRateDataCollectionKey to true)) {
                shippingRateDataCollectionFromVendorsNetworkInterceptor.intercept(chain)
            }
        }
    }

    private fun intercept(request: Request) {
        val response = getResponse(request)
        val chain = FakeChain(request, response)

        brandOrderTokenScope.withBrandOrderToken(expectedBrandToken.toToken()) {
            shippingRateDataCollectionFromVendorsNetworkInterceptor.intercept(chain)
        }
    }

    private fun getResponse(request: Request): Response {
        return Response.Builder()
            .request(request)
            .code(expectedResponseCode)
            .body(expectedResponseBody.toResponseBody("application/json".toMediaType()))
            .protocol(Protocol.HTTP_2)
            .message("http-message")
            .build()
    }

    private fun makePostRequest(requestBody: RequestBody): Request {
        return Request.Builder()
            .url(expectedRequestUrl.toHttpUrl())
            .method("POST", requestBody)
            .build()
    }

    private fun interceptPostRequest(body: RequestBody): Request {
        val request = Request.Builder()
            .url(expectedRequestUrl.toHttpUrl())
            .method("POST", body)
            .build()

        intercept(request)
        return request
    }

    private fun assertShippingRateIsRecorded(expectedRequestMethod: String, expectedRequestJson: String?) {
        val shippingRateRecords = getShippingRateRecord()
        assertThat(shippingRateRecords).isNotEmpty()
        with(shippingRateRecords.last()) {
            assertThat(brandOrderToken).isEqualTo(expectedBrandToken)
            assertThat(requestJson?.let { JsonParser.parseString(it) })
                .isEqualTo(expectedRequestJson?.let { JsonParser.parseString(it) })
            assertThat(requestMethod).isEqualTo(expectedRequestMethod)
            assertThat(requestUrl).isEqualTo(expectedRequestUrl)
            assertThat(responseJson).isEqualTo(expectedResponseBody)
            assertThat(responseCode).isEqualTo(expectedResponseCode)
        }
    }

    private fun getShippingRateRecord(): List<ShippingRateKinesisRecorder.ShippingRateRecord> {
        shippingRateKinesisRecorder.flush()
        return kinesisFirehoseClient.getRecords(
            stream = KinesisFirehoseClient.SHIPPING_RATE_DATA_COLLECTION,
        ) as List<ShippingRateKinesisRecorder.ShippingRateRecord>
    }
}
