package com.faire.shipments.kinesis

import com.faire.core.cache.FakeCaffeineProviderModule
import com.faire.core.firehose.FirehoseRecorderModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.session.ActionScopedHttpServletRequestModule
import com.faire.core.session.ActionScopedRequestInformationModule
import com.faire.core.session.TestSessionDataProviderModule
import com.faire.core.time.TestClock
import com.faire.kafka.FakeKafkaEventProducer
import com.faire.kafka.KafkaEventSettings
import com.faire.kafka.TestKafkaFirehoseModule
import com.faire.localization.NoopStringTranslatorModule
import com.faire.persistence.FakeTransactor
import com.faire.persistence.Transactor
import com.faire.settings.FakeAudienceProfileLookupModule
import com.faire.settings.SettingsMutator
import com.faire.settings.TestSettingsModule
import com.faire.shipments.kinesis.ShippingRateKinesisRecorder.ShippingRateRecord
import com.faire.test.DefaultFaireTestModule
import com.faire.vendor.amazon.FakeKinesisFirehoseClient
import com.faire.vendor.amazon.KinesisFirehoseClient.Companion.SHIPPING_RATE_DATA_COLLECTION
import com.faire.vendor.amazon.TestAmazonKinesisModule
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.Instant
import com.faire.shipping.proto.ShippingRateRecord as ShippingRateRecordProto

private const val PROTO_SHIPPING_RATE_DATA_COLLECTION = "proto_shipping_rate_data_collection"

@TagProductArea(ProductArea.SHIPPING)
@MiskTest(startService = true)
internal class ShippingRateKinesisRecorderKafkaDualWriteTest {
    @MiskTestModule
    val module = ShippingRateKinesisRecorderKafkaDualWriteModule()

    @Inject
    private lateinit var shippingRateKinesisRecorder: ShippingRateKinesisRecorder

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
    fun `converted records are written to kafka when KAFKA_FIREHOSE_STREAMS is enabled`() {
        settingsMutator.writeSingleValue(KafkaEventSettings.KAFKA_FIREHOSE_STREAMS, listOf("*"))

        recordConvertedStream(createdAt = clock.currentInstant())
        shippingRateKinesisRecorder.flush()

        val shippingRate = kafkaEventProducer.sentProto
            .single { it.topic() == PROTO_SHIPPING_RATE_DATA_COLLECTION }
            .value() as ShippingRateRecordProto
        with(shippingRate) {
            assertThat(request_method).isEqualTo("POST")
            assertThat(request_url).isEqualTo("https://example.test/rates")
            assertThat(request_json).isEqualTo("""{"quote":true}""")
            assertThat(response_json).isEqualTo("""{"ok":true}""")
            assertThat(response_code).isEqualTo(200)
            assertThat(brand_order_token).isEqualTo("bo_1")
            assertThat(created_at).isEqualTo(clock.currentTimeMillis())
        }

        assertThat(kafkaEventProducer.sentProto.map { it.topic() }).containsExactly(
            PROTO_SHIPPING_RATE_DATA_COLLECTION,
        )
    }

    @Test
    fun `converted records are not written to kafka when KAFKA_FIREHOSE_STREAMS is empty`() {
        settingsMutator.writeSingleValue(KafkaEventSettings.KAFKA_FIREHOSE_STREAMS, listOf())

        recordConvertedStream(createdAt = clock.currentInstant())
        shippingRateKinesisRecorder.flush()

        assertThat(kafkaEventProducer.sentProto).isEmpty()
        assertThat(kinesisFirehoseClient.getRecordsOrThrow(SHIPPING_RATE_DATA_COLLECTION)).isNotEmpty()
    }

    private fun recordConvertedStream(createdAt: Instant) {
        shippingRateKinesisRecorder.addRecord(
            ShippingRateRecord(
                requestMethod = "POST",
                requestUrl = "https://example.test/rates",
                requestJson = """{"quote":true}""",
                responseJson = """{"ok":true}""",
                responseCode = 200,
                brandOrderToken = "bo_1",
                createdAt = createdAt,
            ),
        )
    }
}

internal class ShippingRateKinesisRecorderKafkaDualWriteModule : KAbstractModule() {
    override fun configure() {
        install(DefaultFaireTestModule())
        install(ActionScopedRequestInformationModule)
        install(ActionScopedHttpServletRequestModule)
        install(FakeAudienceProfileLookupModule)
        install(FakeCaffeineProviderModule())
        install(TestSessionDataProviderModule())
        install(TestSettingsModule())
        install(TestAmazonKinesisModule)
        install(TestKafkaFirehoseModule)
        install(NoopStringTranslatorModule)
        bind<Transactor>().toInstance(FakeTransactor)
        install(FirehoseRecorderModule<ShippingRateRecord, ShippingRateKinesisRecorder>())
    }
}
