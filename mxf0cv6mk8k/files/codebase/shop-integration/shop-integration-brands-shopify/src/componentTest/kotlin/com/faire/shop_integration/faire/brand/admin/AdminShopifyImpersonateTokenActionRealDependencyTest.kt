package com.faire.shop_integration.faire.brand.admin

import com.faire.capabilities.FakeCapabilitiesClient
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.env.BackendConfigKey.SHOPIFY_SALES_CHANNEL_PUBLIC_KEY
import com.faire.core.env.ConfigVars
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.session.GlobalTestSessionDataProvider
import com.faire.core.session.SessionData
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.TestSessionDataProvider
import com.faire.core.time.TestClock
import com.faire.kafka.BackendTestKafkaFirehoseModule
import com.faire.kafka.KafkaEventSettings.KAFKA_FIREHOSE_STREAMS
import com.faire.misk.authentication.FaireAuthModule
import com.faire.settings.SettingsMutator
import com.faire.shop_integration.AdminConstants.BRAND_ADMIN_URL_ROOT
import com.faire.shop_integration.authentication.shopify.BrandsShopifyAuthenticationModule
import com.faire.shop_integration.authentication.shopify.impersonation.ShopifyImpersonationTokenVerifier
import com.faire.shop_integration.authentication.shopify.impersonation.audit.ShopifyImpersonationBatchedFirehoseRecorder
import com.faire.shop_integration.authentication.shopify.impersonation.audit.ShopifyImpersonationEvent
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.faire.vendor.amazon.FakeKinesisFirehoseClient
import com.google.gson.Gson
import com.google.gson.JsonObject
import com.google.inject.Module
import com.google.inject.Provider
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import misk.web.jetty.JettyService
import misk.web.mediatype.MediaTypes
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.Clock
import com.faire.shop_integration.proto.ShopifyImpersonationEvent as ShopifyImpersonationEventProto

private const val AUDIENCE = "shopify-sales-channel-client-id"

/**
 * `DeliveryStreamName.getDeliveryStreamName` returns the unprefixed production name in `Env.TEST` as well as in
 * production, so the production spelling is the key the fake records under.
 */
private const val PRODUCTION_STREAM_NAME = "production-shopify_impersonation_events"

/**
 * The two things about this endpoint that no unit test can reach, both entered over the registered route: that an END
 * comes back as a real 204 with the audit record the teardown exists to leave behind, and that the ADMIN role
 * interceptor is actually attached. Everything else the endpoint decides is unit-tested on `ShopifyImpersonationService`.
 */
@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_ADMIN)
internal class AdminShopifyImpersonateTokenActionRealDependencyTest {
    @MiskTestModule
    val module: Module = Modules.override(
        object : KAbstractModule() {
            override fun configure() {
                install(TestBrandsShopifyModule(useRealShopifyJwtAuthenticator = true))
                install(BrandsShopifyAuthenticationModule())
                install(FaireAuthModule())
                install(BackendTestKafkaFirehoseModule)
            }
        },
    ).with(
        object : KAbstractModule() {
            override fun configure() {
                bind<SessionDataProvider>().to<GlobalTestSessionDataProvider>()
                bind<TestSessionDataProvider>().to<GlobalTestSessionDataProvider>()
            }
        },
    )

    @Inject
    private lateinit var tokenVerifier: ShopifyImpersonationTokenVerifier

    @Inject
    private lateinit var kinesisFirehoseClient: FakeKinesisFirehoseClient

    @Inject
    private lateinit var batchedRecorder: ShopifyImpersonationBatchedFirehoseRecorder

    @Inject
    private lateinit var capabilitiesClient: FakeCapabilitiesClient

    @Inject
    private lateinit var sessionDataProvider: TestSessionDataProvider

    @Inject
    private lateinit var configVars: ConfigVars

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var jettyService: JettyService

    @Inject
    private lateinit var brandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    private lateinit var brandsPosTester: BrandsPosTester
    private lateinit var brandToken: Token<BRAND>
    private lateinit var adminSession: SessionData
    private lateinit var posLinkId: String

    @BeforeEach
    fun setup() {
        configVars.overrideConfigValue(SHOPIFY_SALES_CHANNEL_PUBLIC_KEY, AUDIENCE)
        settingsMutator.writeSingleValue(KAFKA_FIREHOSE_STREAMS, listOf("proto_shopify_impersonation_events"))
        clock.setNow(DateTime(Clock.systemUTC().millis()))
        brandsPosTester = brandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
        brandToken = brandsPosTester.brandToken
        posLinkId = brandsPosTester.posLinkToken!!.id
        adminSession = sessionDataProvider.setAdminUser()
        capabilitiesClient.setUserCapabilities(
            userToken = adminSession.userToken!!,
            newCapabilities = setOf(CapabilityEnum.IMPERSONATE_SHOPIFY_APP_READ_ONLY),
        )
    }

    @Test
    fun `ending a session over the registered route returns no content and audits END`() {
        val expectedActorTokenId = adminSession.userToken!!.id
        val mintResponse = post(mintBody())
        assertThat(mintResponse.code).isEqualTo(200)
        val minted = jsonBody(mintResponse).get("token").asString
        val claims = tokenVerifier.validate(minted)

        val response = post("""{"action":"END","token":"$minted"}""")

        assertThat(response.code).isEqualTo(204)
        batchedRecorder.flush().join()
        with(auditedEvents().last()) {
            assertThat(eventType).isEqualTo(ShopifyImpersonationEventProto.EventType.END)
            assertThat(sid).isEqualTo(claims.sid)
            assertThat(jti).isEqualTo(claims.jti)
            assertThat(actorToken).isEqualTo(expectedActorTokenId)
            assertThat(brandToken).isEqualTo(this@AdminShopifyImpersonateTokenActionRealDependencyTest.brandToken.id)
            assertThat(posLinkId).isEqualTo(this@AdminShopifyImpersonateTokenActionRealDependencyTest.posLinkId)
        }
    }

    @Test
    fun `a session without the admin role is refused before the endpoint can mint or audit anything`() {
        sessionDataProvider.setRolelessUser()

        val response = post(mintBody())

        assertThat(response.code).isEqualTo(401)
        assertThat(auditedEvents()).isEmpty()
    }

    private fun mintBody(): String = """{"action":"MINT","posLinkId":"$posLinkId"}"""

    private fun post(body: String): Response {
        val request = Request.Builder()
            .post(body.toRequestBody(MediaTypes.APPLICATION_JSON.toMediaType()))
            .url(
                jettyService.httpServerUrl.newBuilder()
                    .encodedPath("$BRAND_ADMIN_URL_ROOT/${brandToken.id}/shopify-impersonate-token")
                    .build(),
            )
            .build()
        return OkHttpClient().newCall(request).execute()
    }

    private fun jsonBody(response: Response): JsonObject {
        return Gson().fromJson(response.body.string(), JsonObject::class.java)
    }

    private fun auditedEvents(): List<ShopifyImpersonationEvent> {
        return kinesisFirehoseClient.getRecordsOrEmpty(PRODUCTION_STREAM_NAME)
            .filterIsInstance<ShopifyImpersonationEvent>()
    }
}
