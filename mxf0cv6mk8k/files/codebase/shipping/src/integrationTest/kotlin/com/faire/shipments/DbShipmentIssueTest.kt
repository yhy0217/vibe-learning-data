package com.faire.shipments

import com.faire.common.Token
import com.faire.common.TokenType.SHIPMENT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.proto.shipping.api.ShipmentIssueType.DUTIES_PAYMENT_REQUESTED
import com.faire.shipping.TestShippingAppModule
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test
import java.time.Duration

@TagProductArea(ProductArea.SHIPPING)
@MiskTest(startService = true)
internal class DbShipmentIssueTest {
    @MiskTestModule
    private val module = TestShippingAppModule()

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var dbShipmentIssueFactory: DbShipmentIssue.Factory

    @Test
    fun `create and read shipment issue`() {
        val shipmentToken = Token.generate<SHIPMENT>()

        transactor.callPrimary { session ->
            dbShipmentIssueFactory.create(
                session = session,
                shipmentToken = shipmentToken,
                issueType = DUTIES_PAYMENT_REQUESTED,
                detectedAt = DateTime(2025, 6, 30, 10, 0),
            )
        }

        transactor.callPrimaryReadOnly { session ->
            val issue = ShipmentIssueQueries.findByShipmentToken(session, shipmentToken).single()

            assertThat(issue.token).isNotNull()
            assertThat(issue.shipmentToken).isEqualTo(shipmentToken)
            assertThat(issue.issueType).isEqualTo(DUTIES_PAYMENT_REQUESTED)
            assertThat(issue.detectedAt).isEqualTo(DateTime(2025, 6, 30, 10, 0))
            assertThat(issue.dismissedAt).isNull()
        }

        transactor.callPrimary { session ->
            val issue = ShipmentIssueQueries.findByShipmentToken(session, shipmentToken).single()
            issue.dismissedAt = DateTime(2025, 6, 30, 11, 0)
        }

        transactor.callPrimaryReadOnly { session ->
            val issue = ShipmentIssueQueries.findByShipmentToken(session, shipmentToken).single()

            assertThat(issue.dismissedAt).isEqualTo(DateTime(2025, 6, 30, 11, 0))
        }
    }

    @Test
    fun `dismissing a shipment issue bumps updated_at`() {
        val shipmentToken = Token.generate<SHIPMENT>()

        transactor.callPrimary { session ->
            dbShipmentIssueFactory.create(
                session = session,
                shipmentToken = shipmentToken,
                issueType = DUTIES_PAYMENT_REQUESTED,
                detectedAt = clock.currentDateTime(),
            )
        }

        val originalCreatedAt = transactor.callPrimaryReadOnly { session ->
            ShipmentIssueQueries.findByShipmentToken(session, shipmentToken).single().createdAt
        }

        clock.advance(Duration.ofHours(1))
        val expectedDismissedAt = clock.currentDateTime()

        transactor.callPrimary { session ->
            val dbShipmentIssue = ShipmentIssueQueries.findByShipmentToken(session, shipmentToken).single()
            dbShipmentIssue.dismissedAt = expectedDismissedAt
            session.update(dbShipmentIssue)
        }

        transactor.callPrimaryReadOnly { session ->
            val dbShipmentIssue = ShipmentIssueQueries.findByShipmentToken(session, shipmentToken).single()
            with(dbShipmentIssue) {
                assertThat(dismissedAt).isEqualTo(expectedDismissedAt)
                assertThat(createdAt).isEqualTo(originalCreatedAt)
                assertThat(updatedAt).isEqualTo(expectedDismissedAt)
            }
        }
    }
}
