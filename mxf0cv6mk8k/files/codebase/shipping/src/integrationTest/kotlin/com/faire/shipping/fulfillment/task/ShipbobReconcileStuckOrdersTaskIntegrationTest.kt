package com.faire.shipping.fulfillment.task

import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.FULFILLMENT_ORDER
import com.faire.common.TokenType.FULFILLMENT_REQUEST
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.Transactor
import com.faire.settings.FulfillmentSetting.SHIPBOB_STUCK_ORDER_MINIMUM_AGE_HOURS
import com.faire.settings.SettingsMutator
import com.faire.shipping.TestShippingCrdbAppModule
import com.faire.shipping.fulfillment.jobs.ShipbobReconcileStuckOrderJob
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentRequest
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentShipment
import com.faire.shipping.proto.FulfillmentRequest.FulfillmentStatus
import com.faire.shipping.proto.FulfillmentRequest.PushStatus
import com.faire.shipping.proto.FulfillmentShipmentStatus
import com.faire.shipping.proto.FulfillmentVendor
import com.faire.tasks.TestTaskRunner
import com.faire.test.DisableInjectorCache
import com.google.inject.Module
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.Duration

@MiskTest(startService = true)
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
@DisableInjectorCache
internal class ShipbobReconcileStuckOrdersTaskIntegrationTest {
    @MiskTestModule
    private val module: Module = TestShippingCrdbAppModule()

    @Inject
    private lateinit var taskRunner: TestTaskRunner

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    @CrdbDefaultCustom
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var dbFulfillmentRequestFactory: DbFulfillmentRequest.Factory

    @Inject
    private lateinit var dbFulfillmentShipmentFactory: DbFulfillmentShipment.Factory

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @BeforeEach
    fun setUp() {
        jobPublisher.clearAllJobs()
    }

    @Test
    fun `task publishes a reconcile job for each stuck order older than the age floor`() {
        val stuckToken = createPushedFulfillmentRequest(externalOrderId = "11111")
        clock.advance(Duration.ofDays(6))
        val recentToken = createPushedFulfillmentRequest(externalOrderId = "22222")

        taskRunner.runTask<ShipbobReconcileStuckOrdersTask>()

        val publishedTokens = jobPublisher.takePublishedJobs<ShipbobReconcileStuckOrderJob>()
            .map { it.fulfillmentRequestToken }
        assertThat(publishedTokens).contains(stuckToken)
        assertThat(publishedTokens).doesNotContain(recentToken)
    }

    @Test
    fun `task uses the configured minimum age when choosing stuck orders`() {
        settingsMutator.writeSingleValue(SHIPBOB_STUCK_ORDER_MINIMUM_AGE_HOURS, 24)
        val olderThanFloorToken = createPushedFulfillmentRequest(externalOrderId = "55555")
        clock.advance(Duration.ofHours(30))
        val youngerThanFloorToken = createPushedFulfillmentRequest(externalOrderId = "66666")
        clock.advance(Duration.ofHours(6))

        taskRunner.runTask<ShipbobReconcileStuckOrdersTask>()

        val publishedTokens = jobPublisher.takePublishedJobs<ShipbobReconcileStuckOrderJob>()
            .map { it.fulfillmentRequestToken }
        assertThat(publishedTokens).contains(olderThanFloorToken)
        assertThat(publishedTokens).doesNotContain(youngerThanFloorToken)
    }

    @Test
    fun `task does not publish reconcile jobs for requests that already have a shipment`() {
        val partialToken = createPushedFulfillmentRequest(externalOrderId = "44444")
        transactor.callPrimary { session ->
            dbFulfillmentShipmentFactory.create(
                session = session,
                fulfillmentRequestToken = partialToken,
                shipmentToken = Token.generate<TokenType.SHIPMENT>(),
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                externalShipmentId = "partial-shipment",
                fulfillmentShipmentStatus = FulfillmentShipmentStatus.AWAITING_CARRIER_PICKUP,
            )
        }
        clock.advance(Duration.ofDays(6))

        taskRunner.runTask<ShipbobReconcileStuckOrdersTask>()

        val publishedTokens = jobPublisher.takePublishedJobs<ShipbobReconcileStuckOrderJob>()
            .map { it.fulfillmentRequestToken }
        assertThat(publishedTokens).doesNotContain(partialToken)
    }

    private fun createPushedFulfillmentRequest(externalOrderId: String): Token<FULFILLMENT_REQUEST> {
        return transactor.callPrimary { session ->
            dbFulfillmentRequestFactory.create(
                session = session,
                fulfillmentOrderToken = Token.generate<FULFILLMENT_ORDER>(),
                shippingAddressToken = Token.generate<ADDRESS>(),
                startFulfillmentAt = clock.currentDateTime(),
                totalOrderValue = moneyOf(10_000, "USD"),
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                externalOrderId = externalOrderId,
                pushStatus = PushStatus.PUSHED,
                fulfillmentStatus = FulfillmentStatus.PROCESSING,
                pushedAt = clock.currentDateTime(),
            ).token
        }
    }
}
