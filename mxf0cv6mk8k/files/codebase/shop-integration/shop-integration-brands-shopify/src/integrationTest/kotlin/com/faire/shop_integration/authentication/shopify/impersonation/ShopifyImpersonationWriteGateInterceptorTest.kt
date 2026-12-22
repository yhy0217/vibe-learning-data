package com.faire.shop_integration.authentication.shopify.impersonation

import com.faire.capabilities.TestCapabilitiesModule
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.USER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.session.WriteModeAdjudicator
import com.faire.core.time.TestClock
import com.faire.kafka.BackendTestKafkaFirehoseModule
import com.faire.kafka.FakeKafkaEventProducer
import com.faire.kafka.KafkaEventSettings.KAFKA_FIREHOSE_STREAMS
import com.faire.misk.authentication.FaireAuthModule
import com.faire.settings.SettingsMutator
import com.faire.shop_integration.authentication.shopify.BrandsShopifyAuthenticationModule
import com.faire.shop_integration.authentication.shopify.impersonation.audit.ShopifyImpersonationBatchedFirehoseRecorder
import com.faire.shop_integration.authentication.shopify.impersonation.audit.ShopifyImpersonationEvent
import com.faire.shop_integration.web.ShopifySalesChannelAppScoping
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.vendor.amazon.FakeKinesisFirehoseClient
import com.faire.writemode.WriteMode
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.security.authz.Authenticated
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import misk.web.Post
import misk.web.ResponseContentType
import misk.web.WebActionModule
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.Clock
import java.util.Date
import java.util.concurrent.CopyOnWriteArrayList
import com.faire.shop_integration.proto.ShopifyImpersonationEvent as ShopifyImpersonationEventProto
import misk.web.Response as MiskResponse

private const val SCOPED_WRITE_PATH = "/impersonation-gate-probe-write"
private const val SESSION_ID = "impersonation-gate-session-id"
private const val JWT_ID = "impersonation-gate-jwt-id"
private const val PRODUCTION_STREAM_NAME = "production-shopify_impersonation_events"
private const val PROTO_STREAM_NAME = "proto_shopify_impersonation_events"
private const val WRITE_DETAIL =
    "ShopifyImpersonationWriteGateInterceptorTest.WriteGateProbeAction.write"

/**
 * The one thing about the write gate that no unit test can establish: that a read-write session really is clamped to
 * read-write inside the action body, through the live `WriteModeHelper` -> `ActionScoper` -> [WriteModeAdjudicator]
 * chain that the unit suite has to mock. Every gate decision itself is a unit test on the interceptor.
 */
@MiskTest(startService = true)
@TagProductArea(ProductArea.FAIRESYNC_INTEGRATION_SHOPIFY)
internal class ShopifyImpersonationWriteGateInterceptorTest {
    @MiskTestModule
    val module = object : KAbstractModule() {
        override fun configure() {
            install(TestBrandsShopifyModule(useRealShopifyJwtAuthenticator = true))
            install(BrandsShopifyAuthenticationModule())
            install(FaireAuthModule())
            install(TestCapabilitiesModule)
            install(BackendTestKafkaFirehoseModule)
            install(WebActionModule.create<WriteGateProbeAction>())
        }
    }

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var helper: ShopifyImpersonationTestHelper

    @Inject
    private lateinit var kinesisFirehoseClient: FakeKinesisFirehoseClient

    @Inject
    private lateinit var batchedRecorder: ShopifyImpersonationBatchedFirehoseRecorder

    @Inject
    private lateinit var kafkaEventProducer: FakeKafkaEventProducer

    @Inject
    private lateinit var invocationRecorder: ProbeInvocationRecorder

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private lateinit var issuedAtTime: Date
    private lateinit var brandToken: Token<BRAND>
    private lateinit var sub: String

    @BeforeEach
    fun setup() {
        brandToken = Token.generate()
        sub = Token.generate<USER>().id
        helper.configureSalesChannelKeys()
        settingsMutator.writeSingleValue(KAFKA_FIREHOSE_STREAMS, listOf(PROTO_STREAM_NAME))
        clock.setNow(DateTime(Clock.systemUTC().millis()))
        issuedAtTime = Date(clock.currentTimeMillis())
        helper.linkBrandToShopify(brandToken)
    }

    @Test
    fun `a read-write mutation emits WRITE_INTENT then WRITE_RESULT succeeded on the token's jti`() {
        val token = signImpersonationClaims(WriteMode.WRITE_MODE_RW)

        val response = helper.post(SCOPED_WRITE_PATH, token)

        assertThat(response.code).isEqualTo(200)
        assertThat(response.body.string()).isEqualTo(WriteMode.WRITE_MODE_RW.name)
        assertThat(invocationRecorder.invocations()).containsExactly(SCOPED_WRITE_PATH)

        // The result is emitted through the batched recorder, so it only reaches the client on a flush.
        batchedRecorder.flush().join()
        val events = recordedEvents()
        assertThat(events.map { it.eventType }).containsExactly(
            ShopifyImpersonationEventProto.EventType.WRITE_INTENT,
            ShopifyImpersonationEventProto.EventType.WRITE_RESULT,
        )
        assertThat(events.map { it.jti }).containsOnly(JWT_ID)
        assertThat(events.map { it.sid }).containsOnly(SESSION_ID)
        assertThat(events.map { it.writeMode }).containsOnly(WriteMode.WRITE_MODE_RW)
        assertThat(events.map { it.detail }).containsOnly(WRITE_DETAIL)
        assertThat(events.map { it.actorToken }).containsOnly(sub)
        assertThat(events.map { it.brandToken }).containsOnly(brandToken.id)
        assertThat(events.first().outcome).isNull()
        assertThat(events.last().outcome).isEqualTo("SUCCEEDED")
        with(kafkaEventProducer.sentProto.first()) {
            assertThat(topic()).isEqualTo(PROTO_STREAM_NAME)
            assertThat((value() as ShopifyImpersonationEventProto).event_type)
                .isEqualTo(ShopifyImpersonationEventProto.EventType.WRITE_INTENT)
        }
    }

    @Singleton
    @TagProductArea(ProductArea.TEST)
    class WriteGateProbeAction @Inject internal constructor(
        private val invocationRecorder: ProbeInvocationRecorder,
        private val writeModeAdjudicator: WriteModeAdjudicator,
    ) : WebAction {
        @Post(SCOPED_WRITE_PATH)
        @ResponseContentType(MediaTypes.TEXT_PLAIN_UTF8)
        @Authenticated(services = ["shopify-sales-channel"])
        @ShopifySalesChannelAppScoping
        fun write(): MiskResponse<String> = ok(SCOPED_WRITE_PATH)

        /** The body is the adjudicated write mode, which is what the gate clamps on the way in. */
        private fun ok(path: String): MiskResponse<String> {
            invocationRecorder.record(path)
            return MiskResponse(writeModeAdjudicator.get().name, statusCode = 200)
        }
    }

    /** Records one entry per probe action body that actually ran, so a test can assert a write reached it. */
    @Singleton
    class ProbeInvocationRecorder @Inject constructor() {
        private val paths = CopyOnWriteArrayList<String>()

        fun record(path: String) {
            paths.add(path)
        }

        fun invocations(): List<String> = paths.toList()
    }

    private fun recordedEvents(): List<ShopifyImpersonationEvent> {
        return kinesisFirehoseClient.getRecordsOrEmpty(PRODUCTION_STREAM_NAME)
            .filterIsInstance<ShopifyImpersonationEvent>()
    }

    private fun signImpersonationClaims(writeMode: WriteMode): String {
        return helper.signImpersonationClaims(
            dest = brandToken.id,
            sub = sub,
            sid = SESSION_ID,
            jti = JWT_ID,
            issuedAt = issuedAtTime,
            writeMode = writeMode,
        )
    }
}
