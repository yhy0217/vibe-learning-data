package com.faire.shop_integration.authentication.shopify.impersonation.audit

import com.faire.api.isForbidden
import com.faire.api.isIllegalStateException
import com.faire.core.env.Env
import com.faire.core.env.RealEnv
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shop_integration.authentication.shopify.impersonation.audit.ShopifyImpersonationAuditRecords.DELIVERY_STREAM_NAME
import com.faire.vendor.amazon.FakeKinesisFirehoseClient
import com.faire.vendor.amazon.KinesisFirehoseClient
import com.faire.vendor.amazon.KinesisRecord
import com.faire.vendor.amazon.NoOpKinesisFirehoseClient
import com.faire.writemode.WriteMode
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatCode
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import java.time.Instant
import com.faire.shop_integration.proto.ShopifyImpersonationEvent as ShopifyImpersonationEventProto

private const val SID = "session-id"
private const val ACTOR_TOKEN = "u_actor"
private const val BRAND_TOKEN = "b_brand"
private const val JTI = "jwt-id"
private val OCCURRED_AT = Instant.parse("2026-08-13T17:00:00Z")

@TagProductArea(ProductArea.FAIRESYNC_INTEGRATION_SHOPIFY)
internal class ShopifyImpersonationEventRecorderTest {
    @Test
    fun `blocking START reaches a successful client exactly once`() {
        val client = FakeKinesisFirehoseClient()
        val event = event(ShopifyImpersonationEventProto.EventType.START)

        recorder(client).record(event)

        assertThat(client.deliveryStreamRecords.keys).containsExactly(DELIVERY_STREAM_NAME)
        assertThat(client.getRecordsOrThrow(DELIVERY_STREAM_NAME)).containsExactly(event)
    }

    @Test
    fun `blocking WRITE_INTENT throws when the client does not acknowledge`() {
        val client = FakeKinesisFirehoseClient()
        client.acknowledged = false
        val event = event(ShopifyImpersonationEventProto.EventType.WRITE_INTENT)

        assertThatThrownBy { recorder(client).record(event) }
            .isIllegalStateException("Firehose did not acknowledge the record")
        assertThat(client.getRecordsOrThrow(DELIVERY_STREAM_NAME)).containsExactly(event)
    }

    @Test
    fun `recordOrDeny denies an event that no sink acknowledges`() {
        val client = FakeKinesisFirehoseClient()

        assertThatThrownBy {
            recorder(client, emitAndAwaitAck = { throw IllegalStateException("No sink can acknowledge") })
                .recordOrDeny(event(ShopifyImpersonationEventProto.EventType.START))
        }
            .isForbidden("Shopify impersonation START cannot be audited")
    }

    @Test
    fun `blocking WRITE_INTENT reaches Firehose when it acknowledges`() {
        val client = FakeKinesisFirehoseClient()
        val event = event(ShopifyImpersonationEventProto.EventType.WRITE_INTENT)

        recorder(client).record(event)
        assertThat(client.getRecordsOrThrow(DELIVERY_STREAM_NAME)).containsExactly(event)
    }

    @Test
    fun `END is recorded asynchronously without a blocking putRecords`() {
        val client = FakeKinesisFirehoseClient()
        val emitted = mutableListOf<ShopifyImpersonationEvent>()
        val event = event(ShopifyImpersonationEventProto.EventType.END)

        recorder(client, emitAsync = { emitted.add(it) }).record(event)

        assertThat(emitted).containsExactly(event)
        assertThat(client.deliveryStreamRecords).isEmpty()
    }

    @Test
    fun `WRITE_RESULT is recorded asynchronously`() {
        val emitted = mutableListOf<ShopifyImpersonationEvent>()
        val event = event(ShopifyImpersonationEventProto.EventType.WRITE_RESULT)

        recorder(FakeKinesisFirehoseClient(), emitAsync = { emitted.add(it) }).record(event)

        assertThat(emitted).containsExactly(event)
    }

    @Test
    fun `best-effort END swallows client failures`() {
        val client = FakeKinesisFirehoseClient()

        assertThatCode {
            recorder(
                client = client,
                emitAsync = { throw IllegalStateException("Firehose unavailable") },
            ).record(event(ShopifyImpersonationEventProto.EventType.END))
        }.doesNotThrowAnyException()
        assertThat(client.deliveryStreamRecords).isEmpty()
    }

    @Test
    fun `blocking emit throws for a no-op client instead of recording a silent success`() {
        val testEnv = RealEnv.create(Env.TEST)
        val client = NoOpKinesisFirehoseClient.create(testEnv)

        assertThatThrownBy {
            recorder(client, env = testEnv).record(event(ShopifyImpersonationEventProto.EventType.START))
        }
            .isIllegalStateException("Shopify impersonation audit cannot use a no-op Firehose client")
    }

    @Test
    fun `blocking emit throws when the delivery stream does not exist`() {
        val client = object : KinesisFirehoseClient {
            override fun putRecords(deliveryStream: String, records: List<KinesisRecord>): Boolean {
                throw IllegalStateException("Delivery stream does not exist")
            }
        }

        assertThatThrownBy { recorder(client).record(event(ShopifyImpersonationEventProto.EventType.START)) }
            .isIllegalStateException("Delivery stream does not exist")
    }

    @Test
    fun `blocking emit throws when the stream is not available in the environment`() {
        val client = FakeKinesisFirehoseClient()
        val sandboxEnv = RealEnv.create(Env.SANDBOX)

        assertThatThrownBy {
            recorder(client, env = sandboxEnv).record(event(ShopifyImpersonationEventProto.EventType.WRITE_INTENT))
        }
            .isIllegalStateException(
                "Shopify impersonation audit stream is not available in sandbox: sandbox-shopify_impersonation_events",
            )
        assertThat(client.deliveryStreamRecords).isEmpty()
    }

    @Test
    fun `blocking emit throws when the stream is disabled`() {
        val client = FakeKinesisFirehoseClient()

        assertThatThrownBy {
            recorder(client, disabledStreams = listOf(DELIVERY_STREAM_NAME))
                .record(event(ShopifyImpersonationEventProto.EventType.START))
        }.isIllegalStateException("Shopify impersonation audit stream is disabled: $DELIVERY_STREAM_NAME")
        assertThat(client.deliveryStreamRecords).isEmpty()
    }

    @Test
    fun `blocking emit throws when the stream is disabled after the write is acknowledged`() {
        val client = FakeKinesisFirehoseClient()
        var availabilityChecks = 0
        val recorder = ShopifyImpersonationEventRecorder(
            kinesisFirehoseClient = client,
            env = RealEnv.create(Env.TEST),
            disabledStreams = {
                availabilityChecks += 1
                if (availabilityChecks == 1) {
                    listOf()
                } else {
                    listOf(DELIVERY_STREAM_NAME)
                }
            },
            emitAndAwaitAck = ShopifyImpersonationAuditRecords.acknowledgedBy(client),
            emitAsync = {},
        )

        assertThatThrownBy { recorder.record(event(ShopifyImpersonationEventProto.EventType.START)) }
            .isIllegalStateException("Shopify impersonation audit stream is disabled: $DELIVERY_STREAM_NAME")
        assertThat(client.getRecordsOrThrow(DELIVERY_STREAM_NAME)).hasSize(1)
    }

    @Test
    fun `recordOrDeny returns once the event is durable`() {
        val client = FakeKinesisFirehoseClient()
        val event = event(ShopifyImpersonationEventProto.EventType.WRITE_INTENT)

        assertThatCode { recorder(client).recordOrDeny(event) }.doesNotThrowAnyException()

        assertThat(client.getRecordsOrThrow(DELIVERY_STREAM_NAME)).containsExactly(event)
    }

    @Test
    fun `recordOrDeny denies an event the client does not acknowledge`() {
        val client = FakeKinesisFirehoseClient()
        client.acknowledged = false

        assertThatThrownBy {
            recorder(client).recordOrDeny(event(ShopifyImpersonationEventProto.EventType.WRITE_INTENT))
        }
            .isForbidden("Shopify impersonation WRITE_INTENT cannot be audited")
    }

    @Test
    fun `recordOrDeny denies an event the recorder refuses to deliver`() {
        val testEnv = RealEnv.create(Env.TEST)
        val client = NoOpKinesisFirehoseClient.create(testEnv)

        assertThatThrownBy {
            recorder(client, env = testEnv).recordOrDeny(event(ShopifyImpersonationEventProto.EventType.START))
        }
            .isForbidden("Shopify impersonation START cannot be audited")
    }

    private fun recorder(
        client: KinesisFirehoseClient,
        env: Env = RealEnv.create(Env.TEST),
        disabledStreams: Collection<String> = listOf(),
        emitAndAwaitAck: (ShopifyImpersonationEvent) -> Unit = ShopifyImpersonationAuditRecords.acknowledgedBy(client),
        emitAsync: (ShopifyImpersonationEvent) -> Unit = {},
    ): ShopifyImpersonationEventRecorder {
        return ShopifyImpersonationEventRecorder(
            kinesisFirehoseClient = client,
            env = env,
            disabledStreams = { disabledStreams },
            emitAndAwaitAck = emitAndAwaitAck,
            emitAsync = emitAsync,
        )
    }

    private fun event(eventType: ShopifyImpersonationEventProto.EventType): ShopifyImpersonationEvent {
        return ShopifyImpersonationEvent(
            sid = SID,
            eventType = eventType,
            writeMode = WriteMode.WRITE_MODE_RO,
            actorToken = ACTOR_TOKEN,
            brandToken = BRAND_TOKEN,
            jti = JTI,
            occurredAt = OCCURRED_AT,
        )
    }
}
