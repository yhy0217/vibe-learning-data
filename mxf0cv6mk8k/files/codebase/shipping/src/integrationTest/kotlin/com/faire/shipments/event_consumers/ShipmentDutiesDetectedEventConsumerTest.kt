package com.faire.shipments.event_consumers

import com.faire.common.Token
import com.faire.common.TokenType.SHIPMENT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.proto.easypost.EasyPostTracker
import com.faire.proto.easypost.EasyPostTrackingDetail
import com.faire.proto.shipping.api.ShipmentIssueType.DUTIES_PAYMENT_REQUESTED
import com.faire.settings.SettingsMutator
import com.faire.settings.ShipmentSetting.SHIPMENT_ISSUE_DETECT_ENABLED_260310
import com.faire.shipments.ShipmentDutiesDetectedEvent
import com.faire.shipments.ShipmentIssueQueries
import com.faire.shipments.metrics.ShipmentIssueDetectedMetric
import com.faire.shipments.metrics.ShipmentIssueDetectedMetric.IssueType
import com.faire.shipments.metrics.ShipmentIssueDetectedMetric.Labels
import com.faire.shipping.TestShippingAppModule
import com.faire.shipping.persistence.entities.DbShippingShipment
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SHIPPING)
@MiskTest(startService = true)
internal class ShipmentDutiesDetectedEventConsumerTest {
    @MiskTestModule
    private val module = TestShippingAppModule()

    @Inject private lateinit var consumer: ShipmentDutiesDetectedEventConsumer
    @Inject private lateinit var transactor: Transactor
    @Inject private lateinit var dbShipmentFactory: DbShippingShipment.Factory
    @Inject private lateinit var settingsMutator: SettingsMutator
    @Inject private lateinit var clock: TestClock
    @Inject private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Test
    fun `creates DbShipmentIssue when duties message detected and setting enabled`() {
        val shipmentToken = createOwnedShipment()
        val event = eventWithMessage(
            shipmentToken,
            "ups has initiated contact with the receiver or importer for duty and tax payment",
        )

        consumeBatch(listOf(event))

        transactor.callPrimaryReadOnly { session ->
            val issues = ShipmentIssueQueries.findByShipmentToken(session, shipmentToken, DUTIES_PAYMENT_REQUESTED)
            assertThat(issues).hasSize(1)
            assertThat(issues.single().issueType).isEqualTo(DUTIES_PAYMENT_REQUESTED)
            assertThat(issues.single().dismissedAt).isNull()
        }
    }

    @Test
    fun `does not create DbShipmentIssue when setting disabled`() {
        settingsMutator.writeSingleValue(SHIPMENT_ISSUE_DETECT_ENABLED_260310, false)
        val shipmentToken = createOwnedShipment()
        val event = eventWithMessage(
            shipmentToken,
            "ups has initiated contact with the receiver or importer for duty and tax payment",
        )

        consumeBatch(listOf(event))

        transactor.callPrimaryReadOnly { session ->
            assertThat(ShipmentIssueQueries.findByShipmentToken(session, shipmentToken)).isEmpty()
        }
    }

    @Test
    fun `emits DUTIES_PAYMENT_REQUESTED metric when duties issue detected`() {
        // given
        val shipmentToken = createOwnedShipment()
        val event = eventWithMessage(shipmentToken, "duties or taxes are due")

        // when
        consumeBatch(listOf(event))

        // then
        assertThatMetric(ShipmentIssueDetectedMetric)
            .withLabels(Labels.ISSUE_TYPE withValue IssueType.DUTIES_PAYMENT_REQUESTED)
            .hasCountOf(1)
    }

    @Test
    fun `does not create DbShipmentIssue when no duties keywords in messages`() {
        val shipmentToken = createOwnedShipment()
        val event = eventWithMessage(shipmentToken, "package is out for delivery")

        consumeBatch(listOf(event))

        transactor.callPrimaryReadOnly { session ->
            assertThat(ShipmentIssueQueries.findByShipmentToken(session, shipmentToken)).isEmpty()
        }
    }

    @Test
    fun `does not create duplicate DbShipmentIssue when issue already exists`() {
        val shipmentToken = createOwnedShipment()
        val event = eventWithMessage(
            shipmentToken,
            "ups has initiated contact with the receiver or importer for duty and tax payment",
        )

        consumeBatch(listOf(event))
        consumeBatch(listOf(event))

        transactor.callPrimaryReadOnly { session ->
            assertThat(ShipmentIssueQueries.findByShipmentToken(session, shipmentToken, DUTIES_PAYMENT_REQUESTED))
                .hasSize(1)
        }
    }

    @Test
    fun `does not create DbShipmentIssue when easyPostTracker is null`() {
        val shipmentToken = createOwnedShipment()
        val event = ShipmentDutiesDetectedEvent(shipmentToken = shipmentToken, easyPostTracker = null)

        consumeBatch(listOf(event))

        transactor.callPrimaryReadOnly { session ->
            assertThat(ShipmentIssueQueries.findByShipmentToken(session, shipmentToken)).isEmpty()
        }
    }

    private fun createOwnedShipment(): Token<SHIPMENT> {
        return transactor.callPrimary { session ->
            dbShipmentFactory.create(session, brandOwnerToken = Token.generate()).token
        }
    }

    private fun consumeBatch(events: List<ShipmentDutiesDetectedEvent>) {
        actionScopedRequestInformationProvider.enteringActionScope {
            consumer.consumeBatch(events)
        }
    }

    private fun eventWithMessage(shipmentToken: Token<SHIPMENT>, message: String): ShipmentDutiesDetectedEvent =
        ShipmentDutiesDetectedEvent(
            shipmentToken = shipmentToken,
            easyPostTracker = EasyPostTracker(
                tracking_details = listOf(
                    EasyPostTrackingDetail(
                        status = EasyPostTracker.Status.in_transit,
                        message = message,
                        datetime = clock.currentDateTime().toString(),
                    ),
                ),
            ),
        )
}
