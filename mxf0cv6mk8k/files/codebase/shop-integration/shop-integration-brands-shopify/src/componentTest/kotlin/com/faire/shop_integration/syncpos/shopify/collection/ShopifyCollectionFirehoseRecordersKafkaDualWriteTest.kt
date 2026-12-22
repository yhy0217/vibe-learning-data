package com.faire.shop_integration.syncpos.shopify.collection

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
import com.faire.shop_integration.syncpos.shopify.collection.ShopifyCollectionProductsFirehoseRecorder.ShopifyCollectionProductRecord
import com.faire.test.DefaultFaireTestModule
import com.faire.vendor.amazon.FakeKinesisFirehoseClient
import com.faire.vendor.amazon.TestAmazonKinesisModule
import com.graphql.client.shopify.generated.enums.ProductStatus
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import com.faire.shop_integration.proto.ShopifyCollectionProductRecord as ShopifyCollectionProductRecordProto

private const val PROTO_SHOPIFY_COLLECTION_PRODUCTS = "proto_shopify_collection_products"
private const val COLLECTION_ID = 42L
private const val EXTERNAL_ID = "gid://shopify/Product/1"
private const val RANK = 3
private const val TITLE = "Mug"
private const val DESCRIPTION_HTML = "<p>Mug</p>"
private const val VARIANT_INVENTORY_QUANTITY_SUM = 17
private const val PRODUCT_JSON = """{"id":"gid://shopify/Product/1"}"""

@TagProductArea(ProductArea.BRAND_SHOPIFY_PERFORMANCE_TRACKING)
@MiskTest(startService = true)
internal class ShopifyCollectionFirehoseRecordersKafkaDualWriteTest {
    @MiskTestModule
    val module = ShopifyCollectionFirehoseRecordersKafkaDualWriteModule()

    @Inject
    private lateinit var recorder: ShopifyCollectionProductsFirehoseRecorder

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

        recordAndFlush()

        val sentRecord = kafkaEventProducer.sentProto.single()
        assertThat(sentRecord.topic()).isEqualTo(PROTO_SHOPIFY_COLLECTION_PRODUCTS)
        assertThat(sentRecord.value()).isEqualTo(
            ShopifyCollectionProductRecordProto(
                collection_id = COLLECTION_ID,
                external_id = EXTERNAL_ID,
                rank = RANK,
                title = TITLE,
                description_html = DESCRIPTION_HTML,
                published_to_sales_channel = true,
                published_to_shopify_online_store = false,
                variant_inventory_quantity_sum = VARIANT_INVENTORY_QUANTITY_SUM,
                status = ProductStatus.ACTIVE.name,
                product_json = PRODUCT_JSON,
                created_at = clock.currentTimeMillis(),
            ),
        )
        assertThat(
            kinesisFirehoseClient.getRecordsOrThrow(
                ShopifyCollectionProductsFirehoseRecorder.SHOPIFY_COLLECTION_PRODUCTS_STREAM,
            ),
        ).isNotEmpty()
    }

    @Test
    fun `converted record is not written to kafka when KAFKA_FIREHOSE_STREAMS is empty`() {
        settingsMutator.writeSingleValue(KafkaEventSettings.KAFKA_FIREHOSE_STREAMS, listOf())

        recordAndFlush()

        assertThat(kafkaEventProducer.sentProto).isEmpty()
        assertThat(
            kinesisFirehoseClient.getRecordsOrThrow(
                ShopifyCollectionProductsFirehoseRecorder.SHOPIFY_COLLECTION_PRODUCTS_STREAM,
            ),
        ).isNotEmpty()
    }

    private fun recordAndFlush() {
        recorder.sendToFirehose(
            listOf(
                ShopifyCollectionProductRecord(
                    collectionId = COLLECTION_ID,
                    externalId = EXTERNAL_ID,
                    rank = RANK,
                    title = TITLE,
                    descriptionHtml = DESCRIPTION_HTML,
                    publishedToSalesChannel = true,
                    publishedToShopifyOnlineStore = false,
                    variantInventoryQuantitySum = VARIANT_INVENTORY_QUANTITY_SUM,
                    status = ProductStatus.ACTIVE,
                    productJson = PRODUCT_JSON,
                    createdAt = clock.currentInstant(),
                ),
            ),
        )
        recorder.flush()
    }
}

internal class ShopifyCollectionFirehoseRecordersKafkaDualWriteModule : KAbstractModule() {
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
        install(
            FirehoseRecorderModule<ShopifyCollectionProductRecord, ShopifyCollectionProductsFirehoseRecorder>(),
        )
    }
}
