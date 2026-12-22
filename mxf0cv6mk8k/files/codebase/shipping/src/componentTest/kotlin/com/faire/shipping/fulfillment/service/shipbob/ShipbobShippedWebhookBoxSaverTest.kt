package com.faire.shipping.fulfillment.service.shipbob

import com.faire.api.isBadRequest
import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.FULFILLMENT_ORDER
import com.faire.common.TokenType.FULFILLMENT_REQUEST
import com.faire.core.env.FakeEnvModule
import com.faire.core.jobqueue.TestJobPublisherModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.observability.metrics.test.MetricAssert
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.FaireCockroachDbPersistenceTestRule
import com.faire.persistence.TestCrdbDefaultCustomModuleAddOn
import com.faire.persistence.Transactor
import com.faire.shipments.ShippingAppName.SHIPPING_CRDB_MIGRATION_PATH
import com.faire.shipments.ShippingCrdbSchemaSuppressionsModule
import com.faire.shipping.fulfillment.jobs.ShipbobOrderShippedPayloadShipment
import com.faire.shipping.fulfillment.jobs.ShipbobShipmentPushJob
import com.faire.shipping.fulfillment.persistence.FulfillmentShipmentDbSeeder
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentRequest
import com.faire.shipping.fulfillment.persistence.entities.FulfillmentEntitiesModule
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentShipmentQueries
import com.faire.shipping.fulfillment.service.shipbob.ShipbobShipmentPushMetrics.WebhookBox
import com.faire.shipping.fulfillment.service.shipbob.ShipbobShipmentPushMetrics.WebhookBoxResult
import com.faire.shipping.proto.FulfillmentVendor
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.Rule
import org.junit.Test

@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class ShipbobShippedWebhookBoxSaverTest {
    @get:Rule
    val rule = FaireCockroachDbPersistenceTestRule.Builder()
        .withMigrationResourcePath(SHIPPING_CRDB_MIGRATION_PATH)
        .extraModules(
            TestCrdbDefaultCustomModuleAddOn,
            FulfillmentEntitiesModule,
            ShippingCrdbSchemaSuppressionsModule,
            FakeEnvModule,
            TestJobPublisherModule(),
        )
        .build()

    @Inject
    private lateinit var saver: ShipbobShippedWebhookBoxSaver

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var fulfillmentShipmentDbSeeder: FulfillmentShipmentDbSeeder

    @Inject
    private lateinit var dbFulfillmentRequestFactory: DbFulfillmentRequest.Factory

    @Inject
    @CrdbDefaultCustom
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Test
    fun `saves the boxes it can use and drops cancelled and exception boxes`() {
        val fulfillmentRequestToken = seedRequest()

        save(
            fulfillmentRequestToken,
            createShipbobOrderShippedPayloadShipment(id = 601),
            createShipbobOrderShippedPayloadShipment(id = 602, status = "Cancelled"),
            createShipbobOrderShippedPayloadShipment(id = 603, status = "Exception"),
        )

        assertThat(storedExternalShipmentIds(fulfillmentRequestToken)).containsExactly("601")
        assertThat(jobPublisher.publishedJobs<ShipbobShipmentPushJob>())
            .containsExactly(ShipbobShipmentPushJob(fulfillmentRequestToken))
        assertWebhookBoxCount(WebhookBoxResult.SAVED, 1)
        assertWebhookBoxCount(WebhookBoxResult.DROPPED_CANCELLED, 1)
        assertWebhookBoxCount(WebhookBoxResult.DROPPED_EXCEPTION, 1)
    }

    @Test
    fun `logs an error for a box without an id even when nothing else is saved`() {
        val fulfillmentRequestToken = seedRequest()

        save(fulfillmentRequestToken, createShipbobOrderShippedPayloadShipment(id = null))

        assertThat(storedExternalShipmentIds(fulfillmentRequestToken)).isEmpty()
        assertThat(jobPublisher.publishedJobs<ShipbobShipmentPushJob>()).isEmpty()
        assertThat(TestErrorAppender.takeLastMessage()).isEqualTo("Dropped ShipBob boxes from the shipped webhook")
        assertWebhookBoxCount(WebhookBoxResult.DROPPED_NULL_ID, 1)
    }

    @Test
    fun `keeps an already known box as it is and does not publish a push job`() {
        val fulfillmentRequestToken = seedRequest()
        fulfillmentShipmentDbSeeder.seedUnlinked(fulfillmentRequestToken, externalShipmentId = "701", trackingCode = "TRK701")

        save(
            fulfillmentRequestToken,
            createShipbobOrderShippedPayloadShipment(
                id = 701,
                tracking = createShipbobOrderShippedPayloadTracking(trackingNumber = "TRK701-NEW"),
            ),
        )

        assertThat(storedTrackingCodes(fulfillmentRequestToken)).containsExactly("TRK701")
        assertThat(jobPublisher.publishedJobs<ShipbobShipmentPushJob>()).isEmpty()
        assertWebhookBoxCount(WebhookBoxResult.ALREADY_KNOWN, 1)
    }

    @Test
    fun `rejects a webhook for a fulfillment request that does not exist`() {
        val fulfillmentRequestToken = Token.generate<FULFILLMENT_REQUEST>()

        assertThatThrownBy {
            save(fulfillmentRequestToken, createShipbobOrderShippedPayloadShipment(id = 801))
        }.isBadRequest("order.shipped webhook referenceId ${fulfillmentRequestToken.id} has no fulfillment request")

        assertThat(jobPublisher.publishedJobs<ShipbobShipmentPushJob>()).isEmpty()
    }

    private fun save(fulfillmentRequestToken: Token<FULFILLMENT_REQUEST>, vararg shipments: ShipbobOrderShippedPayloadShipment) {
        saver.save(
            fulfillmentRequestToken,
            createShipbobOrderShippedPayload(referenceId = fulfillmentRequestToken.id, shipments = shipments.toList()),
        )
    }

    private fun assertWebhookBoxCount(result: WebhookBoxResult, count: Int) {
        MetricAssert.assertThatMetric(WebhookBox)
            .withLabels(
                WebhookBox.Labels.RESULT withValue result,
                WebhookBox.Labels.ALERTS withValue result.alerts,
            )
            .hasCountOf(count)
    }

    private fun seedRequest(): Token<FULFILLMENT_REQUEST> = transactor.callPrimary { session ->
        dbFulfillmentRequestFactory.create(
            session = session,
            fulfillmentOrderToken = Token.generate<FULFILLMENT_ORDER>(),
            shippingAddressToken = Token.generate<ADDRESS>(),
            startFulfillmentAt = clock.currentDateTime(),
            totalOrderValue = moneyOf(10_000, "USD"),
            fulfillmentVendor = FulfillmentVendor.SHIPBOB,
            externalOrderId = "9001",
        ).token
    }

    private fun storedExternalShipmentIds(fulfillmentRequestToken: Token<FULFILLMENT_REQUEST>): List<String?> =
        transactor.callPrimaryReadOnly { session ->
            FulfillmentShipmentQueries.findByFulfillmentRequestToken(session, fulfillmentRequestToken)
                .map { it.externalShipmentId }
        }

    private fun storedTrackingCodes(fulfillmentRequestToken: Token<FULFILLMENT_REQUEST>): List<String?> =
        transactor.callPrimaryReadOnly { session ->
            FulfillmentShipmentQueries.findByFulfillmentRequestToken(session, fulfillmentRequestToken)
                .map { it.trackingCode }
        }
}
