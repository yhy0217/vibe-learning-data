package com.faire.shipping.fulfillment.task

import com.faire.common.Token
import com.faire.common.TokenType.FULFILLMENT_REQUEST
import com.faire.common.time.jodaStandardSeconds
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
import com.faire.settings.FulfillmentSetting.ENABLE_SHIPBOB_SHIPMENT_PUSH_261112
import com.faire.settings.SettingsMutator
import com.faire.shipping.TestShippingCrdbAppModule
import com.faire.shipping.fulfillment.jobs.ShipbobShipmentPushJob
import com.faire.shipping.fulfillment.persistence.FulfillmentShipmentDbSeeder
import com.faire.shipping.fulfillment.service.shipbob.ShipbobShipmentPushMetrics.BacklogBoxes
import com.faire.shipping.fulfillment.service.shipbob.ShipbobShipmentPushMetrics.BacklogKind
import com.faire.shipping.fulfillment.service.shipbob.ShipbobShipmentPushMetrics.OldestPushableBoxAge
import com.faire.tasks.TestTaskRunner
import com.faire.test.DisableInjectorCache
import com.google.inject.Module
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import java.time.Duration

@MiskTest(startService = true)
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
@DisableInjectorCache
@ExtendWith(TestMetricsExtension::class)
internal class ShipbobShipmentPushSweeperTaskIntegrationTest {
    @MiskTestModule
    private val module: Module = TestShippingCrdbAppModule()

    @Inject
    private lateinit var taskRunner: TestTaskRunner

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var fulfillmentShipmentDbSeeder: FulfillmentShipmentDbSeeder

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @BeforeEach
    fun setUp() {
        jobPublisher.clearAllJobs()
    }

    @Test
    fun `publishes one push job per fulfillment request with pushable boxes or a pending delivery`() {
        val oldRequest = Token.generate<FULFILLMENT_REQUEST>()
        fulfillmentShipmentDbSeeder.seedUnlinked(oldRequest, "101")
        clock.advance(Duration.ofDays(16))
        fulfillmentShipmentDbSeeder.seedUnlinked(oldRequest, "102")
        val newRequest = Token.generate<FULFILLMENT_REQUEST>()
        fulfillmentShipmentDbSeeder.seedUnlinked(newRequest, "201")
        val pendingDeliveryRequest = Token.generate<FULFILLMENT_REQUEST>()
        fulfillmentShipmentDbSeeder.seedLinkedWithPendingDelivery(pendingDeliveryRequest)

        taskRunner.runTask<ShipbobShipmentPushSweeperTask>()

        assertThat(jobPublisher.takePublishedJobs<ShipbobShipmentPushJob>()).containsExactlyInAnyOrder(
            ShipbobShipmentPushJob(oldRequest),
            ShipbobShipmentPushJob(newRequest),
            ShipbobShipmentPushJob(pendingDeliveryRequest),
        )
        MetricAssert.assertThatMetric(OldestPushableBoxAge).hasValueOf(Duration.ofDays(16).jodaStandardSeconds)
        MetricAssert.assertThatMetric(BacklogBoxes)
            .withLabels(BacklogBoxes.Labels.KIND withValue BacklogKind.PUSHABLE)
            .hasValueOf(3)
        MetricAssert.assertThatMetric(BacklogBoxes)
            .withLabels(BacklogBoxes.Labels.KIND withValue BacklogKind.PENDING_DELIVERY)
            .hasValueOf(1)
    }

    @Test
    fun `records the backlog without publishing when the push is paused`() {
        settingsMutator.writeSingleValue(ENABLE_SHIPBOB_SHIPMENT_PUSH_261112, false)
        fulfillmentShipmentDbSeeder.seedUnlinked(Token.generate(), "101")
        clock.advance(Duration.ofMinutes(10))

        taskRunner.runTask<ShipbobShipmentPushSweeperTask>()

        assertThat(jobPublisher.takePublishedJobs<ShipbobShipmentPushJob>()).isEmpty()
        MetricAssert.assertThatMetric(OldestPushableBoxAge).hasValueOf(Duration.ofMinutes(10).jodaStandardSeconds)
        MetricAssert.assertThatMetric(BacklogBoxes)
            .withLabels(BacklogBoxes.Labels.KIND withValue BacklogKind.PUSHABLE)
            .hasValueOf(1)
    }
}
