package com.faire.catalogs.product_listing_quality.content_suggestions

import com.faire.catalogs.product_listing_quality.service.content_suggestions.ListingQualityProductChangeEvent
import com.faire.catalogs.product_listing_quality.service.content_suggestions.ListingQualityProductChangeKinesisRecorder
import com.faire.common.Token
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.PRODUCT
import com.faire.core.firehose.FirehoseRecorderModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.kafka.FakeKafkaEventProducer
import com.faire.kafka.KafkaEventSettings
import com.faire.kafka.TestKafkaFirehoseModule
import com.faire.localization.NoopStringTranslatorModule
import com.faire.persistence.FakeMysqlModule
import com.faire.proto.data.Product
import com.faire.settings.SettingsMutator
import com.faire.settings.TestSettingsMementoModule
import com.faire.test.FaireTestRule
import com.faire.vendor.amazon.FakeKinesisFirehoseClient
import com.faire.vendor.amazon.KinesisFirehoseClient.Companion.LQ_PRODUCT_CONTENT_CHANGE_LOG
import com.faire.vendor.amazon.TestAmazonKinesisModule
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import com.faire.proto.product_listing_quality.ListingQualityProductChangeEvent as ListingQualityProductChangeEventProto

private const val PROTO_LQ_PRODUCT_CONTENT_CHANGE_LOG = "proto_lq_product_content_change_log"
private const val PRODUCT_VERSION = 3L
private const val PRODUCT_NAME = "Mug"
private const val PRODUCT_DESCRIPTION = "A ceramic mug"

private val PRODUCT_TOKEN = Token.generate<PRODUCT>()
private val BEST_IMAGE_TOKEN = Token.generate<IMAGE>()
private val OTHER_IMAGE_TOKEN = Token.generate<IMAGE>()

@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
internal class ListingQualityFirehoseRecordersKafkaDualWriteTest {
    @get:Rule
    val rule: FaireTestRule = FaireTestRule.Builder()
        .extraModules(
            FirehoseRecorderModule<ListingQualityProductChangeEvent, ListingQualityProductChangeKinesisRecorder>(),
            FakeMysqlModule,
            NoopStringTranslatorModule,
            TestAmazonKinesisModule,
            TestKafkaFirehoseModule,
            TestSettingsMementoModule,
        )
        .build()

    @Inject
    private lateinit var recorder: ListingQualityProductChangeKinesisRecorder

    @Inject
    private lateinit var kafkaEventProducer: FakeKafkaEventProducer

    @Inject
    private lateinit var kinesisFirehoseClient: FakeKinesisFirehoseClient

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var clock: TestClock

    @Before
    fun setUp() {
        kafkaEventProducer.reset()
        kinesisFirehoseClient.reset()
    }

    @Test
    fun `converted record is written to kafka when KAFKA_FIREHOSE_STREAMS is enabled`() {
        settingsMutator.writeSingleValue(KafkaEventSettings.KAFKA_FIREHOSE_STREAMS, listOf("*"))

        recordAndFlush()

        val sentProto = kafkaEventProducer.sentProto.single()
        assertThat(sentProto.topic()).isEqualTo(PROTO_LQ_PRODUCT_CONTENT_CHANGE_LOG)
        assertThat(sentProto.value()).isEqualTo(
            ListingQualityProductChangeEventProto(
                product_token = PRODUCT_TOKEN.id,
                version = PRODUCT_VERSION,
                name = PRODUCT_NAME,
                description = PRODUCT_DESCRIPTION,
                best_image_token = BEST_IMAGE_TOKEN.id,
                image_tokens = listOf(BEST_IMAGE_TOKEN.id, OTHER_IMAGE_TOKEN.id),
                lifecycle_state = Product.LifecycleState.PUBLISHED,
                changed_at = clock.currentTimeMillis(),
            ),
        )
        assertThat(kinesisFirehoseClient.getRecordsOrThrow(LQ_PRODUCT_CONTENT_CHANGE_LOG).single())
            .isEqualTo(buildRecord())
    }

    @Test
    fun `converted record is not written to kafka when KAFKA_FIREHOSE_STREAMS is empty`() {
        settingsMutator.writeSingleValue(KafkaEventSettings.KAFKA_FIREHOSE_STREAMS, listOf())

        recordAndFlush()

        assertThat(kafkaEventProducer.sentProto).isEmpty()
        assertThat(kinesisFirehoseClient.getRecordsOrThrow(LQ_PRODUCT_CONTENT_CHANGE_LOG).single())
            .isEqualTo(buildRecord())
    }

    private fun recordAndFlush() {
        recorder.addRecord(buildRecord())
        recorder.flush()
    }

    private fun buildRecord(): ListingQualityProductChangeEvent = ListingQualityProductChangeEvent(
        productToken = PRODUCT_TOKEN.id,
        version = PRODUCT_VERSION,
        name = PRODUCT_NAME,
        description = PRODUCT_DESCRIPTION,
        bestImageToken = BEST_IMAGE_TOKEN.id,
        imageTokens = listOf(BEST_IMAGE_TOKEN.id, OTHER_IMAGE_TOKEN.id),
        lifecycleState = Product.LifecycleState.PUBLISHED,
        changedAt = clock.currentInstant(),
    )
}
