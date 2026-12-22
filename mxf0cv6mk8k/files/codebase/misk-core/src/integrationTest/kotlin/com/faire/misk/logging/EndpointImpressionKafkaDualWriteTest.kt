package com.faire.misk.logging

import com.faire.api_impressions.ApiEventsWebserverKinesisRecorder
import com.faire.api_impressions.ApiEventsWebserverKinesisRecorder.EndpointImpression
import com.faire.api_impressions.EndpointImpressionsModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.TestClock
import com.faire.kafka.FakeKafkaEventProducer
import com.faire.kafka.KafkaEventSettings
import com.faire.kafka.TestKafkaFirehoseModule
import com.faire.localization.NoopStringTranslatorModule
import com.faire.misk.TestMiskCoreModule
import com.faire.settings.SettingsMutator
import com.faire.vendor.amazon.FakeKinesisFirehoseClient
import com.faire.vendor.amazon.KinesisFirehoseClient.Companion.API_EVENTS_WEBSERVER_STREAM
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.Instant
import java.util.concurrent.TimeUnit
import com.faire.events.proto.EndpointImpression as EndpointImpressionProto

private const val PROTO_API_EVENTS_WEBSERVER = "proto_api_events_webserver"
private const val PATH = "/api/put/{token}"
private const val METHOD = "PUT"

@MiskTest(startService = true)
@TagProductArea(ProductArea.WEBSERVER)
internal class EndpointImpressionKafkaDualWriteTest {
    @MiskTestModule
    private val module = EndpointImpressionKafkaDualWriteModule()

    @Inject
    private lateinit var recorder: ApiEventsWebserverKinesisRecorder

    @Inject
    private lateinit var kafkaEventProducer: FakeKafkaEventProducer

    @Inject
    private lateinit var kinesisFirehoseClient: FakeKinesisFirehoseClient

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var clock: TestClock

    @BeforeEach
    fun setUp() {
        kafkaEventProducer.reset()
        kinesisFirehoseClient.reset()
    }

    @Test
    fun `converted record is written to kafka when KAFKA_FIREHOSE_STREAMS is enabled`() {
        settingsMutator.writeSingleValue(KafkaEventSettings.KAFKA_FIREHOSE_STREAMS, listOf("*"))
        val podStartedAt = clock.currentInstant()
        clock.advance(2, TimeUnit.HOURS)

        recordAndFlush(createImpression(podStartedAt = podStartedAt))

        val proto = kafkaEventProducer.sentProto
            .single { it.topic() == PROTO_API_EVENTS_WEBSERVER }
            .value() as EndpointImpressionProto
        with(proto) {
            assertThat(path).isEqualTo(PATH)
            assertThat(method).isEqualTo(METHOD)
            assertThat(event_type).isEqualTo(EndpointImpressionProto.ImpressionType.REQUEST)
            assertThat(pod_started_at).isEqualTo(podStartedAt.toEpochMilli())
            assertThat(created_at).isEqualTo(clock.currentTimeMillis())
        }
    }

    @Test
    fun `converted record is not written to kafka when KAFKA_FIREHOSE_STREAMS is empty`() {
        settingsMutator.writeSingleValue(KafkaEventSettings.KAFKA_FIREHOSE_STREAMS, listOf())
        val impression = createImpression(podStartedAt = clock.currentInstant())

        recordAndFlush(impression)

        assertThat(kafkaEventProducer.sentProto).isEmpty()
        assertThat(kinesisFirehoseClient.popRecords(API_EVENTS_WEBSERVER_STREAM)).containsExactly(impression)
    }

    private fun createImpression(podStartedAt: Instant): EndpointImpression {
        return EndpointImpression(
            path = PATH,
            method = METHOD,
            eventType = EndpointImpressionProto.ImpressionType.REQUEST,
            podStartedAt = podStartedAt,
            createdAt = clock.currentInstant(),
        )
    }

    private fun recordAndFlush(impression: EndpointImpression) {
        recorder.addRecord(impression)
        recorder.flush()
    }
}

private class EndpointImpressionKafkaDualWriteModule : KAbstractModule() {
    override fun configure() {
        install(TestMiskCoreModule())
        install(NoopStringTranslatorModule)
        install(TestKafkaFirehoseModule)
        install(EndpointImpressionsModule)
    }
}
