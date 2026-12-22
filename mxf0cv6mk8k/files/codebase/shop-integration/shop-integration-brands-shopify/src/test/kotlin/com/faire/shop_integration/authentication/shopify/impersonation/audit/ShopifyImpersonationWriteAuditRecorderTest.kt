package com.faire.shop_integration.authentication.shopify.impersonation.audit

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER_POS_LINK
import com.faire.common.TokenType.USER
import com.faire.common.toDateTime
import com.faire.core.env.Env
import com.faire.core.env.RealEnv
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.shop_integration.authentication.shopify.impersonation.ImpersonationClaims
import com.faire.shop_integration.authentication.shopify.impersonation.ImpersonationContext
import com.faire.shop_integration.authentication.shopify.impersonation.audit.ShopifyImpersonationWriteAuditRecorder.Outcome
import com.faire.vendor.amazon.FakeKinesisFirehoseClient
import com.faire.writemode.WriteMode.WRITE_MODE_RW
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatCode
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.Instant
import java.util.Date
import com.faire.shop_integration.proto.ShopifyImpersonationEvent as ShopifyImpersonationEventProto

private const val ACTION_NAME = "UpdateBrandSettingsAction.update"
private const val SESSION_ID = "impersonation-session-id"
private const val JWT_ID = "impersonation-jwt-id"
private const val AUDIENCE = "shopify-app-client-id"
private const val OCCURRED_AT_MILLIS = 1_700_000_000_000L

@TagProductArea(ProductArea.FAIRESYNC_INTEGRATION_SHOPIFY)
internal class ShopifyImpersonationWriteAuditRecorderTest {
    private val clock = TestClock()
    private val brandToken: Token<BRAND> = Token.generate()
    private val actorToken: Token<USER> = Token.generate()
    private val posLinkId: String = Token.generate<RETAILER_POS_LINK>().id

    @BeforeEach
    fun setUp() {
        clock.setNow(OCCURRED_AT_MILLIS.toDateTime())
    }

    @Test
    fun `an acknowledged intent carries the token identity and the action name`() {
        val firehoseClient = FakeKinesisFirehoseClient()

        auditRecorder(firehoseClient).requireIntentRecorded(context(), ACTION_NAME)

        val event = ShopifyImpersonationAuditRecords.recordedOn(firehoseClient).single()
        assertThat(event.eventType).isEqualTo(ShopifyImpersonationEventProto.EventType.WRITE_INTENT)
        assertThat(event.sid).isEqualTo(SESSION_ID)
        assertThat(event.jti).isEqualTo(JWT_ID)
        assertThat(event.writeMode).isEqualTo(WRITE_MODE_RW)
        assertThat(event.actorToken).isEqualTo(actorToken.id)
        assertThat(event.brandToken).isEqualTo(brandToken.id)
        assertThat(event.posLinkId).isEqualTo(posLinkId)
        assertThat(event.detail).isEqualTo(ACTION_NAME)
        assertThat(event.outcome).isNull()
        assertThat(event.occurredAt).isEqualTo(Instant.ofEpochMilli(OCCURRED_AT_MILLIS))
    }

    @Test
    fun `a result pairs with its intent on jti and carries the outcome`() {
        val asyncEvents = mutableListOf<ShopifyImpersonationEvent>()
        val firehoseClient = FakeKinesisFirehoseClient()
        val recorder = auditRecorder(firehoseClient, emitAsync = { asyncEvents.add(it) })

        recorder.requireIntentRecorded(context(), ACTION_NAME)
        recorder.recordResult(context(), ACTION_NAME, Outcome.SUCCEEDED)

        val intent = ShopifyImpersonationAuditRecords.recordedOn(firehoseClient).single()
        val result = asyncEvents.single()
        assertThat(result.eventType).isEqualTo(ShopifyImpersonationEventProto.EventType.WRITE_RESULT)
        assertThat(result.jti).isEqualTo(intent.jti)
        assertThat(result.detail).isEqualTo(ACTION_NAME)
        assertThat(result.outcome).isEqualTo("SUCCEEDED")
        assertThat(result.writeMode).isEqualTo(WRITE_MODE_RW)
    }

    @Test
    fun `a failed mutation records a failed result`() {
        val asyncEvents = mutableListOf<ShopifyImpersonationEvent>()
        val recorder = auditRecorder(FakeKinesisFirehoseClient(), emitAsync = { asyncEvents.add(it) })

        recorder.recordResult(context(), ACTION_NAME, Outcome.FAILED)

        assertThat(asyncEvents.single().outcome).isEqualTo("FAILED")
    }

    @Test
    fun `a result that cannot be delivered does not fail the request`() {
        val recorder = auditRecorder(
            FakeKinesisFirehoseClient(),
            emitAsync = { error("firehose unavailable") },
        )

        assertThatCode {
            recorder.recordResult(context(), ACTION_NAME, Outcome.SUCCEEDED)
        }.doesNotThrowAnyException()
    }

    private fun auditRecorder(
        firehoseClient: FakeKinesisFirehoseClient,
        emitAsync: (ShopifyImpersonationEvent) -> Unit = {},
    ): ShopifyImpersonationWriteAuditRecorder {
        return ShopifyImpersonationWriteAuditRecorder(
            eventRecorder = ShopifyImpersonationEventRecorder(
                kinesisFirehoseClient = firehoseClient,
                env = RealEnv.create(Env.TEST),
                disabledStreams = { listOf() },
                emitAndAwaitAck = ShopifyImpersonationAuditRecords.acknowledgedBy(firehoseClient),
                emitAsync = emitAsync,
            ),
            clock = clock,
        )
    }

    private fun context(): ImpersonationContext {
        return ImpersonationContext.fromVerified(
            ImpersonationClaims.create(
                dest = brandToken.id,
                sub = actorToken.id,
                aud = AUDIENCE,
                sid = SESSION_ID,
                jti = JWT_ID,
                issuedAt = Date(OCCURRED_AT_MILLIS),
                writeMode = WRITE_MODE_RW,
                posLinkId = posLinkId,
            ),
        )
    }
}
