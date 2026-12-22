package com.faire.carts.client

import com.faire.carts.proto.CartsServiceClient
import com.faire.carts.proto.GetCartSummaryRequest
import com.faire.common.RedactedString
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART
import com.faire.core.context.ActionScopedRequestContextModule
import com.faire.core.env.BackendConfigKey
import com.faire.core.env.ConfigVars
import com.faire.core.env.ServiceName
import com.faire.core.http.OkHttpClientConfigKey
import com.faire.core.http.OkHttpClientModule
import com.faire.core.http.S2sGrpcClientFactory
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.session.ActionScopedRequestInformationModule
import com.faire.core.session.RequestInformation.Companion.PERF_DARK_READ_HEADER
import com.faire.core.session.SessionData.Companion.WEB_REQUEST_SESSION_HEADER
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.core.session.TestAuthenticationTokenProvider
import com.faire.core.session.TestSessionDataProviderModule
import com.faire.persistence.FakeMysqlModule
import com.faire.proto.carts.CartSummaryResponseV2
import com.faire.proto.carts.GetFaireSourceCartSummaryRequest
import com.faire.proto.carts.LoadStrategy
import com.faire.settings.TestSettingsMementoModule
import com.faire.test.DefaultFaireTestModule
import com.squareup.wire.ProtoAdapter
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.Headers
import okhttp3.Protocol
import okio.Buffer
import okio.GzipSource
import okio.buffer
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val INCOMING_SESSION_TOKEN = "incoming-session-token"
private const val AUTH_PROVIDER_SESSION_TOKEN = "auth-provider-session-token"
private const val DARK_READ_HEADER_VALUE = "true"

@MiskTest(startService = false)
@TagProductArea(ProductArea.CART)
internal class CartsServiceClientCartSummaryTest {
    @MiskTestModule
    private val module = object : KAbstractModule() {
        override fun configure() {
            install(DefaultFaireTestModule())
            install(FakeMysqlModule)
            install(TestSessionDataProviderModule())
            install(TestSettingsMementoModule)
            install(ActionScopedRequestContextModule)
            install(ActionScopedRequestInformationModule)
            install(OkHttpClientModule)
            bind<ServiceName>().toInstance(ServiceName("backend"))
        }
    }

    @Inject
    private lateinit var s2sGrpcClientFactory: S2sGrpcClientFactory

    @Inject
    private lateinit var configVars: ConfigVars

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Inject
    private lateinit var authenticationTokenProvider: TestAuthenticationTokenProvider

    private val server = MockWebServer()

    private val brandToken = Token.generate<BRAND>()
    private val otherBrandToken = Token.generate<BRAND>()
    private val cartsResponse = CartSummaryResponseV2(
        cartToken = Token.generate<CART>().id,
        brandCartSummaries = mapOf(
            brandToken.id to CartSummaryResponseV2.BrandCartSummary(brandToken = brandToken.id),
        ),
    )

    @BeforeEach
    fun setUp() {
        server.protocols = listOf(Protocol.H2_PRIOR_KNOWLEDGE)
        server.start()
        configVars.overrideConfigValue(BackendConfigKey.CARTS_BASE_URL, server.url("/").toString())
        authenticationTokenProvider.set(RedactedString(AUTH_PROVIDER_SESSION_TOKEN))
    }

    @AfterEach
    fun tearDown() {
        server.close()
    }

    @Test
    fun `GetCartSummary sends the raw parameters with the session and the dark-read header`() {
        server.enqueueCartsResponse()
        val getCartSummaryRequest = GetCartSummaryRequest(
            brandTokens = listOf(brandToken.id, otherBrandToken.id),
            isSideCart = true,
            loadStrategy = LoadStrategy.PRELOAD,
        )

        val response = inDarkReadRequestScope {
            createCartsServiceClient().GetCartSummary().executeBlocking(getCartSummaryRequest)
        }

        val request = server.takeRequest()
        with(request) {
            assertThat(url.encodedPath).isEqualTo("/faire.carts.CartsService/GetCartSummary")
            assertThat(decodeGrpcMessage(GetCartSummaryRequest.ADAPTER)).isEqualTo(getCartSummaryRequest)
        }
        assertForwardsSessionAndDarkRead(request, expectedSessionToken = AUTH_PROVIDER_SESSION_TOKEN)
        assertThat(response).isEqualTo(cartsResponse)
    }

    @Test
    fun `GetCartSummary copies the incoming session header when S2S_ONLY_SEND_AUTH_PROVIDER is off`() {
        configVars.overrideConfigValue(OkHttpClientConfigKey.S2S_ONLY_SEND_AUTH_PROVIDER, "false")
        server.enqueueCartsResponse()

        inDarkReadRequestScope {
            createCartsServiceClient().GetCartSummary().executeBlocking(GetCartSummaryRequest())
        }

        assertForwardsSessionAndDarkRead(server.takeRequest(), expectedSessionToken = INCOMING_SESSION_TOKEN)
    }

    @Test
    fun `GetFaireSourceCartSummary sends the raw request with the session and the dark-read header`() {
        server.enqueueCartsResponse()
        val faireSourceRequest = GetFaireSourceCartSummaryRequest(
            brandTokens = listOf(brandToken.id, otherBrandToken.id),
            includeOnlySelectedItems = true,
        )

        val response = inDarkReadRequestScope {
            createCartsServiceClient().GetFaireSourceCartSummary().executeBlocking(faireSourceRequest)
        }

        val request = server.takeRequest()
        with(request) {
            assertThat(url.encodedPath).isEqualTo("/faire.carts.CartsService/GetFaireSourceCartSummary")
            assertThat(decodeGrpcMessage(GetFaireSourceCartSummaryRequest.ADAPTER)).isEqualTo(faireSourceRequest)
        }
        assertForwardsSessionAndDarkRead(request, expectedSessionToken = AUTH_PROVIDER_SESSION_TOKEN)
        assertThat(response).isEqualTo(cartsResponse)
    }

    private fun createCartsServiceClient(): CartsServiceClient =
        CartsServiceClientModule.providesCartsServiceClient(s2sGrpcClientFactory, configVars)

    private fun <T> inDarkReadRequestScope(block: () -> T): T =
        actionScopedRequestInformationProvider.withRequestInformationOverride(
            headers = mapOf(
                WEB_REQUEST_SESSION_HEADER to INCOMING_SESSION_TOKEN,
                PERF_DARK_READ_HEADER to DARK_READ_HEADER_VALUE,
            ),
            enterActionScope = true,
            block = block,
        )

    private fun assertForwardsSessionAndDarkRead(request: RecordedRequest, expectedSessionToken: String) {
        with(request.headers) {
            assertThat(values(WEB_REQUEST_SESSION_HEADER)).containsExactly(expectedSessionToken)
            assertThat(get(PERF_DARK_READ_HEADER)).isEqualTo(DARK_READ_HEADER_VALUE)
        }
    }

    private fun <M : Any> RecordedRequest.decodeGrpcMessage(adapter: ProtoAdapter<M>): M {
        val frame = Buffer().write(body!!)
        val isCompressed = frame.readByte().toInt() == 1
        val message = Buffer().apply { write(frame, frame.readInt().toLong()) }
        return adapter.decode(if (isCompressed) GzipSource(message).buffer() else message)
    }

    private fun MockWebServer.enqueueCartsResponse() {
        val message = cartsResponse.encode()
        enqueue(
            MockResponse.Builder()
                .code(200)
                .setHeader("Content-Type", "application/grpc")
                .body(Buffer().writeByte(0).writeInt(message.size).write(message))
                .trailers(Headers.headersOf("grpc-status", "0"))
                .build(),
        )
    }
}
