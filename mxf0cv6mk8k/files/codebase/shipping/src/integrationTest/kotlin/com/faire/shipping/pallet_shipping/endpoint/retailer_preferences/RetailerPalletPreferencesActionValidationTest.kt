package com.faire.shipping.pallet_shipping.endpoint.retailer_preferences

import com.faire.capabilities.FakeCapabilitiesClient
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.ORDER
import com.faire.common.TokenType.RETAILER
import com.faire.core.http.httpHeadersOf
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.TestEndpointInvoker
import com.faire.proto.data.RetailerPalletPreference.ACCEPTED
import com.faire.proto.data.RetailerPalletPreference.UNCONFIRMED
import com.faire.proto.shipping.RetailerAddressPalletPreference
import com.faire.proto.shipping.RetailerAddressPalletPreferenceList
import com.faire.shipping.ShippingUserSessionTestFixture
import com.faire.shipping.backend_views.ShippingAddressSeeder
import com.faire.webserver.ExtraMediaTypes
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import misk.web.mediatype.MediaTypes
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val PATH = "/api/v3/shipping/retailer/pallet-preferences"

/**
 * Exercises the POST over HTTP so Misk's `RequestValidationInterceptor` runs: the proto `tokenType` and
 * `maxSize` rules on `RetailerAddressPalletPreferenceList` only apply through that interceptor, which the
 * in-process calls in [RetailerPalletPreferencesActionTest] bypass. The session is bound globally so the
 * Jetty request thread sees the retailer session set up by the test.
 */
@MiskTest(startService = true)
@TagProductArea(ProductArea.SHIPPING)
internal class RetailerPalletPreferencesActionValidationTest {
    @MiskTestModule
    private val module = RetailerPalletPreferencesTestModule()

    @Inject
    private lateinit var endpointInvoker: TestEndpointInvoker

    @Inject
    private lateinit var shippingAddressSeeder: ShippingAddressSeeder

    @Inject
    private lateinit var userSessionTestFixture: ShippingUserSessionTestFixture

    @Inject
    private lateinit var capabilitiesClient: FakeCapabilitiesClient

    private lateinit var addressToken: Token<ADDRESS>

    @BeforeEach
    fun setUp() {
        val retailerToken = Token.generate<RETAILER>()
        val userToken = userSessionTestFixture.setUpRetailerUserSession(retailerToken)
        capabilitiesClient.addUserCapability(userToken, CapabilityEnum.RETAILER_VIEW_OWN_ACCOUNT)
        addressToken = shippingAddressSeeder.create(retailerToken = retailerToken)
    }

    @Test
    fun `post with a well-formed request passes input validation`() {
        post(
            RetailerAddressPalletPreferenceList(
                preferences = listOf(RetailerAddressPalletPreference(addressToken = addressToken.id, preference = ACCEPTED)),
            ),
        ).use { response ->
            assertThat(response.code).isEqualTo(200)
        }
    }

    @Test
    fun `post rejects an addressToken of the wrong token type with 400`() {
        post(
            RetailerAddressPalletPreferenceList(
                preferences = listOf(
                    RetailerAddressPalletPreference(addressToken = Token.generate<BRAND>().id, preference = ACCEPTED),
                ),
            ),
        ).use { response ->
            assertThat(response.code).isEqualTo(400)
            assertThat(response.body.string()).contains("preferences[0].addressToken")
        }
    }

    @Test
    fun `post rejects a promptedOrderToken of the wrong token type with 400`() {
        post(
            RetailerAddressPalletPreferenceList(
                preferences = listOf(
                    RetailerAddressPalletPreference(addressToken = addressToken.id, preference = UNCONFIRMED),
                ),
                promptedOrderToken = Token.generate<BRAND>().id,
            ),
        ).use { response ->
            assertThat(response.code).isEqualTo(400)
            assertThat(response.body.string()).contains("promptedOrderToken")
        }
    }

    @Test
    fun `post with a well-formed promptedOrderToken passes input validation`() {
        post(
            RetailerAddressPalletPreferenceList(
                preferences = listOf(
                    RetailerAddressPalletPreference(addressToken = addressToken.id, preference = UNCONFIRMED),
                ),
                promptedOrderToken = Token.generate<ORDER>().id,
            ),
        ).use { response ->
            assertThat(response.code).isEqualTo(200)
        }
    }

    @Test
    fun `get and post serve protobuf when requested and still accept json`() {
        val expectedAddressToken = addressToken.id
        val request = RetailerAddressPalletPreferenceList(
            preferences = listOf(
                RetailerAddressPalletPreference(addressToken = expectedAddressToken, preference = ACCEPTED),
            ),
        )

        endpointInvoker.get(path = PATH).use { response ->
            assertThat(response.code).isEqualTo(200)
            assertThat(response.body.contentType().toString()).isEqualTo(MediaTypes.APPLICATION_JSON)
        }

        endpointInvoker.invoke(
            path = PATH,
            method = "POST",
            requestBody = request.encode().toRequestBody(ExtraMediaTypes.APPLICATION_PROTOBUF.toMediaType()),
            headers = protobufAcceptHeaders(),
        ).use { response ->
            assertProtobufPreference(response, expectedAddressToken)
        }

        endpointInvoker.invoke(
            path = PATH,
            method = "GET",
            headers = protobufAcceptHeaders(),
        ).use { response ->
            assertProtobufPreference(response, expectedAddressToken)
        }
    }

    private fun assertProtobufPreference(response: Response, expectedAddressToken: String) {
        assertThat(response.code).isEqualTo(200)
        assertThat(response.body.contentType().toString()).isEqualTo(ExtraMediaTypes.APPLICATION_PROTOBUF)
        with(RetailerAddressPalletPreferenceList.ADAPTER.decode(response.body.bytes()).preferences.single()) {
            assertThat(addressToken).isEqualTo(expectedAddressToken)
            assertThat(preference).isEqualTo(ACCEPTED)
        }
    }

    private fun post(request: RetailerAddressPalletPreferenceList): Response =
        endpointInvoker.post(path = PATH, request = request)

    private fun protobufAcceptHeaders() = httpHeadersOf("Accept" to ExtraMediaTypes.APPLICATION_PROTOBUF)
}
