package com.faire.catalogs.products.inventory_signals

import com.faire.catalogs.inventory.api.ProductOptionInventoryStatus
import com.faire.catalogs.inventory.signals.service.ForecastDemandSource
import com.faire.catalogs.products.inventory_signals.service.InventoryDaysOfSupplyShadowKinesisRecorder
import com.faire.catalogs.products.inventory_signals.service.InventoryDaysOfSupplyShadowRecord
import com.faire.core.cache.FakeCaffeineProviderModule
import com.faire.core.firehose.FirehoseRecorderModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.session.ActionScopedHttpServletRequestModule
import com.faire.core.session.ActionScopedRequestInformationModule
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
import com.faire.test.DefaultFaireTestModule
import com.faire.vendor.amazon.FakeKinesisFirehoseClient
import com.faire.vendor.amazon.KinesisFirehoseClient.Companion.INVENTORY_DAYS_OF_SUPPLY_SHADOW_STREAM_NAME
import com.faire.vendor.amazon.TestAmazonKinesisModule
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import com.faire.products.proto.InventoryDaysOfSupplyShadowRecord as InventoryDaysOfSupplyShadowRecordProto

private const val PROTO_INVENTORY_DAYS_OF_SUPPLY_SHADOW = "proto_inventory_daysofsupply_shadow"

@TagProductArea(ProductArea.INVENTORY)
@MiskTest(startService = true)
internal class InventorySignalsFirehoseRecordersKafkaDualWriteTest {
    @MiskTestModule
    val module = InventorySignalsFirehoseRecordersKafkaDualWriteModule()

    @Inject
    private lateinit var recorder: InventoryDaysOfSupplyShadowKinesisRecorder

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

        val sent = kafkaEventProducer.sentProto.single()
        assertThat(sent.topic()).isEqualTo(PROTO_INVENTORY_DAYS_OF_SUPPLY_SHADOW)
        assertThat(sent.value()).isEqualTo(
            InventoryDaysOfSupplyShadowRecordProto(
                computed_at = clock.currentTimeMillis(),
                product_option_token = "po_1",
                product_token = "p_1",
                available_units = 180L,
                low_stock_lead_time_days = 14,
                existing_status = "IN_STOCK",
                forecast_days_of_supply = 11.5,
                forecast_status = "LOW_STOCK",
                stockout_week_start = "2026-09-21",
                demand_source = "FORECAST",
                forecast_as_of_week = "2026-09-07",
                forecast_model_version = "dos_weekly_v3",
            ),
        )
        assertThat(kinesisFirehoseClient.getRecordsOrThrow(INVENTORY_DAYS_OF_SUPPLY_SHADOW_STREAM_NAME)).isNotEmpty()
    }

    @Test
    fun `converted record is not written to kafka when KAFKA_FIREHOSE_STREAMS is empty`() {
        settingsMutator.writeSingleValue(KafkaEventSettings.KAFKA_FIREHOSE_STREAMS, listOf())

        recordAndFlush()

        assertThat(kafkaEventProducer.sentProto).isEmpty()
        assertThat(kinesisFirehoseClient.getRecordsOrThrow(INVENTORY_DAYS_OF_SUPPLY_SHADOW_STREAM_NAME)).isNotEmpty()
    }

    private fun recordAndFlush() {
        recorder.addRecord(
            InventoryDaysOfSupplyShadowRecord(
                computedAt = clock.currentInstant(),
                productOptionToken = "po_1",
                productToken = "p_1",
                availableUnits = 180L,
                lowStockLeadTimeDays = 14,
                existingStatus = ProductOptionInventoryStatus.IN_STOCK,
                forecastDaysOfSupply = 11.5,
                forecastStatus = ProductOptionInventoryStatus.LOW_STOCK,
                stockoutWeekStart = "2026-09-21",
                demandSource = ForecastDemandSource.FORECAST,
                forecastAsOfWeek = "2026-09-07",
                forecastModelVersion = "dos_weekly_v3",
            ),
        )
        recorder.flush()
    }
}

internal class InventorySignalsFirehoseRecordersKafkaDualWriteModule : KAbstractModule() {
    override fun configure() {
        install(DefaultFaireTestModule())
        install(ActionScopedRequestInformationModule)
        install(ActionScopedHttpServletRequestModule)
        install(FakeAudienceProfileLookupModule)
        install(FakeCaffeineProviderModule())
        install(NoopStringTranslatorModule)
        bind<Transactor>().toInstance(FakeTransactor)
        install(TestSettingsModule())
        install(TestAmazonKinesisModule)
        install(TestKafkaFirehoseModule)
        install(FirehoseRecorderModule<InventoryDaysOfSupplyShadowRecord, InventoryDaysOfSupplyShadowKinesisRecorder>())
    }
}
