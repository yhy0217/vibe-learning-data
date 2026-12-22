package com.faire.products.taxonomy_predictor

import com.faire.common.TestRandomsModule
import com.faire.core.firehose.FirehoseRecorderModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.TestClock
import com.faire.kafka.FakeKafkaEventProducer
import com.faire.kafka.KafkaEventSettings
import com.faire.kafka.TestKafkaFirehoseModule
import com.faire.product.purchasability.LogProductPurchasabilityKinesisWriter.ProductPurchasabilityLog
import com.faire.product.purchasability.ProductPurchasabilityLogKinesisRecorder
import com.faire.settings.FakeSettings
import com.faire.settings.SettingsMutator
import com.faire.taxonomy.GptTagRegenerateRecord
import com.faire.taxonomy.GptTagRegenerateRecorder
import com.faire.test.BackendComponentTestRule
import com.faire.test.BackendDbInfraTestModule
import com.faire.test.FaireTestRule
import com.faire.vendor.amazon.FakeKinesisFirehoseClient
import com.faire.vendor.amazon.KinesisFirehoseClient.Companion.EPHEMERAL_TAXONOMY_PREDICTOR_LOG
import com.faire.vendor.amazon.KinesisFirehoseClient.Companion.GPT_TAGS_PRODUCTS_TO_GENERATE_STREAM_NAME
import com.faire.vendor.amazon.KinesisFirehoseClient.Companion.PRODUCT_PURCHASABILITY_LOG
import com.faire.vendor.amazon.KinesisFirehoseClient.Companion.TAXONOMY_PREDICTOR_LOG
import com.faire.vendor.amazon.TestAmazonKinesisModule
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.time.Instant
import com.faire.product.proto.ProductPurchasabilityLog as ProductPurchasabilityLogProto
import com.faire.products.proto.EphemeralTaxonomyPredictorLogData as EphemeralTaxonomyPredictorLogDataProto
import com.faire.products.proto.TaxonomyPredictorLogData as TaxonomyPredictorLogDataProto
import com.faire.taxonomy.proto.GptTagRegenerateRecord as GptTagRegenerateRecordProto

private const val PROTO_EPHEMERAL_TAXONOMY_PREDICTOR_LOG = "proto_ephemeral_taxonomy_predictor_log"
private const val PROTO_TAXONOMY_PREDICTOR_LOG = "proto_taxonomy_predictor_log"
private const val PROTO_GPT_TAGS_PRODUCTS_TO_GENERATE = "proto_gpt_tags_products_to_generate"
private const val PROTO_PRODUCT_PURCHASABILITY_LOG = "proto_product_purchasability_log"
private const val PRODUCT_TOKEN = "p_token"
private const val ATTRIBUTE_TOKEN = "ta_token"
private const val TAXONOMY_TYPE_TOKEN = "tt_token"

@TagProductArea(ProductArea.TAXONOMY)
internal class TaxonomyPredictorFirehoseRecordersKafkaDualWriteTest {
    @get:Rule
    val rule: FaireTestRule = BackendComponentTestRule.Builder()
        .addModules(
            BackendDbInfraTestModule,
            TestRandomsModule(),
            TestAmazonKinesisModule,
            TaxonomyPredictorFirehoseRecordersKafkaDualWriteModule(),
        )
        .addOverrideModules(
            FakeSettings.createModule(definitions = setOf(KafkaEventSettings)),
            TestKafkaFirehoseModule,
        )
        .build()

    @Inject
    private lateinit var ephemeralTaxonomyPredictorLogKinesisRecorder: EphemeralTaxonomyPredictorLogKinesisRecorder

    @Inject
    private lateinit var taxonomyPredictorLogKinesisRecorder: TaxonomyPredictorLogKinesisRecorder

    @Inject
    private lateinit var gptTagRegenerateRecorder: GptTagRegenerateRecorder

    @Inject
    private lateinit var productPurchasabilityLogKinesisRecorder: ProductPurchasabilityLogKinesisRecorder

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
    fun `converted records are written to kafka when KAFKA_FIREHOSE_STREAMS is enabled`() {
        settingsMutator.writeSingleValue(KafkaEventSettings.KAFKA_FIREHOSE_STREAMS, listOf("*"))

        recordConvertedStreams(createdAt = clock.currentInstant())
        flushConvertedStreams()

        val ephemeral = kafkaEventProducer.sentProto
            .single { it.topic() == PROTO_EPHEMERAL_TAXONOMY_PREDICTOR_LOG }
            .value() as EphemeralTaxonomyPredictorLogDataProto
        with(ephemeral) {
            assertThat(product_name).isEqualTo("Mug")
            assertThat(brand_name).isEqualTo("Brand")
            assertThat(model_response).isEqualTo("Kitchen > Drinkware")
            assertThat(created_at).isEqualTo(clock.currentTimeMillis())
        }

        val taxonomy = kafkaEventProducer.sentProto
            .single { it.topic() == PROTO_TAXONOMY_PREDICTOR_LOG }
            .value() as TaxonomyPredictorLogDataProto
        with(taxonomy) {
            assertThat(product_token).isEqualTo(PRODUCT_TOKEN)
            assertThat(product_name).isEqualTo("Mug")
            assertThat(fallback_triggered).isTrue()
            assertThat(created_at).isEqualTo(clock.currentTimeMillis())
        }

        val gptTag = kafkaEventProducer.sentProto
            .single { it.topic() == PROTO_GPT_TAGS_PRODUCTS_TO_GENERATE }
            .value() as GptTagRegenerateRecordProto
        with(gptTag) {
            assertThat(product_token).isEqualTo(PRODUCT_TOKEN)
            assertThat(attribute_token).isEqualTo(ATTRIBUTE_TOKEN)
            assertThat(reason).isEqualTo(GptTagRegenerateRecordProto.Reason.PRODUCT_UPDATE)
            assertThat(created_at).isEqualTo(clock.currentTimeMillis())
            assertThat(taxonomy_type_token).isEqualTo(TAXONOMY_TYPE_TOKEN)
        }

        val purchasability = kafkaEventProducer.sentProto
            .single { it.topic() == PROTO_PRODUCT_PURCHASABILITY_LOG }
            .value() as ProductPurchasabilityLogProto
        with(purchasability) {
            assertThat(product_token).isEqualTo(PRODUCT_TOKEN)
            assertThat(version).isEqualTo(12L)
            assertThat(is_purchasable).isTrue()
            assertThat(created_at).isEqualTo(clock.currentTimeMillis())
        }

        assertThat(kafkaEventProducer.sentProto.map { it.topic() }).containsExactlyInAnyOrder(
            PROTO_EPHEMERAL_TAXONOMY_PREDICTOR_LOG,
            PROTO_TAXONOMY_PREDICTOR_LOG,
            PROTO_GPT_TAGS_PRODUCTS_TO_GENERATE,
            PROTO_PRODUCT_PURCHASABILITY_LOG,
        )
    }

    @Test
    fun `converted records are not written to kafka when KAFKA_FIREHOSE_STREAMS is empty`() {
        settingsMutator.writeSingleValue(KafkaEventSettings.KAFKA_FIREHOSE_STREAMS, listOf())

        recordConvertedStreams(createdAt = clock.currentInstant())
        flushConvertedStreams()

        assertThat(kafkaEventProducer.sentProto).isEmpty()
        assertThat(kinesisFirehoseClient.getRecordsOrThrow(EPHEMERAL_TAXONOMY_PREDICTOR_LOG)).isNotEmpty()
        assertThat(kinesisFirehoseClient.getRecordsOrThrow(TAXONOMY_PREDICTOR_LOG)).isNotEmpty()
        assertThat(kinesisFirehoseClient.getRecordsOrThrow(GPT_TAGS_PRODUCTS_TO_GENERATE_STREAM_NAME)).isNotEmpty()
        assertThat(kinesisFirehoseClient.getRecordsOrThrow(PRODUCT_PURCHASABILITY_LOG)).isNotEmpty()
    }

    private fun recordConvertedStreams(createdAt: Instant) {
        ephemeralTaxonomyPredictorLogKinesisRecorder.addRecord(
            EphemeralTaxonomyPredictorLogData(
                productName = "Mug",
                productDescription = "Ceramic mug",
                brandName = "Brand",
                brandDescription = "Home goods",
                imageUrl = "https://example.com/mug.jpg",
                modelResponse = "Kitchen > Drinkware",
                finalTaxonomyType = "Drinkware",
                requestedPredictor = createdAt,
                responsedPredictor = createdAt,
                createdAt = createdAt,
            ),
        )
        taxonomyPredictorLogKinesisRecorder.addRecord(
            TaxonomyPredictorLogData(
                productToken = PRODUCT_TOKEN,
                productName = "Mug",
                productDescription = "Ceramic mug",
                brandName = "Brand",
                brandDescription = "Home goods",
                imageUrl = "https://example.com/mug.jpg",
                modelResponse = "Kitchen > Drinkware",
                fallbackTriggered = true,
                finalTaxonomyType = "Drinkware",
                originalTaxonomyType = "Kitchen",
                requestedPredictor = createdAt,
                responsedPredictor = createdAt,
                createdAt = createdAt,
            ),
        )
        gptTagRegenerateRecorder.addRecord(
            GptTagRegenerateRecord(
                productToken = PRODUCT_TOKEN,
                attributeToken = ATTRIBUTE_TOKEN,
                reason = GptTagRegenerateRecordProto.Reason.PRODUCT_UPDATE,
                createdAt = createdAt,
                triggeredAt = createdAt,
                taxonomyTypeToken = TAXONOMY_TYPE_TOKEN,
            ),
        )
        productPurchasabilityLogKinesisRecorder.addRecord(
            ProductPurchasabilityLog(
                productToken = PRODUCT_TOKEN,
                version = 12L,
                isPurchasable = true,
                createdAt = createdAt,
                mdcOp = "op-id",
            ),
        )
    }

    private fun flushConvertedStreams() {
        ephemeralTaxonomyPredictorLogKinesisRecorder.flush()
        taxonomyPredictorLogKinesisRecorder.flush()
        gptTagRegenerateRecorder.flush()
        productPurchasabilityLogKinesisRecorder.flush()
    }
}

private class TaxonomyPredictorFirehoseRecordersKafkaDualWriteModule : KAbstractModule() {
    override fun configure() {
        install(FirehoseRecorderModule<EphemeralTaxonomyPredictorLogData, EphemeralTaxonomyPredictorLogKinesisRecorder>())
        install(FirehoseRecorderModule<TaxonomyPredictorLogData, TaxonomyPredictorLogKinesisRecorder>())
        install(FirehoseRecorderModule<GptTagRegenerateRecord, GptTagRegenerateRecorder>())
        install(FirehoseRecorderModule<ProductPurchasabilityLog, ProductPurchasabilityLogKinesisRecorder>())
    }
}
