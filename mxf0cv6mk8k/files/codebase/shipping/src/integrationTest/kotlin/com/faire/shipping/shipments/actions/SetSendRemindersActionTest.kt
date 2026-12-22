package com.faire.shipping.shipments.actions

import com.faire.api.isNotFound
import com.faire.common.Token
import com.faire.common.TokenType.SHIPMENT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.persistence.Transactor
import com.faire.proto.shipping.api.SetSendRemindersRequest
import com.faire.proto.shipping.api.SetSendRemindersResponse
import com.faire.shipping.TestShippingAppModule
import com.faire.shipping.backend_views.ShippingRetailerSeeder
import com.faire.shipping.persistence.entities.DbShippingShipment
import com.faire.shipping.persistence.queries.ShippingShipmentQueries
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.SHIPPING)
internal class SetSendRemindersActionTest {
    @MiskTestModule
    private val module = TestShippingAppModule(useProbeOnlyMysqlTransactor = true)

    @Inject
    private lateinit var action: SetSendRemindersAction

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var dbShipmentFactory: DbShippingShipment.Factory

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Inject
    private lateinit var shippingRetailerSeeder: ShippingRetailerSeeder

    @Test
    fun `enableReminders=false flips the column and response reflects new value`() {
        val retailerToken = shippingRetailerSeeder.create()
        val shipmentToken = transactor.callPrimary { session ->
            dbShipmentFactory.create(session = session, retailerOwnerToken = retailerToken).token
        }

        val response = setSendReminders(
            shipmentToken = shipmentToken,
            request = SetSendRemindersRequest(enableReminders = false),
        )

        assertThat(response.shipment?.token).isEqualTo(shipmentToken.id)
        assertThat(response.shipment?.sendReminders).isFalse()

        transactor.callPrimaryReadOnly { session ->
            val dbShipment = ShippingShipmentQueries.findByToken(session, shipmentToken)
            assertThat(dbShipment.sendReminders).isFalse()
        }
    }

    @Test
    fun `enableReminders=true re-enables reminders after they were disabled`() {
        val retailerToken = shippingRetailerSeeder.create()
        val shipmentToken = transactor.callPrimary { session ->
            val dbShipment = dbShipmentFactory.create(session = session, retailerOwnerToken = retailerToken)
            dbShipment.sendReminders = false
            session.update(dbShipment)
            dbShipment.token
        }

        val response = setSendReminders(
            shipmentToken = shipmentToken,
            request = SetSendRemindersRequest(enableReminders = true),
        )

        assertThat(response.shipment?.sendReminders).isTrue()

        transactor.callPrimaryReadOnly { session ->
            val dbShipment = ShippingShipmentQueries.findByToken(session, shipmentToken)
            assertThat(dbShipment.sendReminders).isTrue()
        }
    }

    @Test
    fun `omitted enableReminders is treated as false (mirrors monolith behavior)`() {
        val retailerToken = shippingRetailerSeeder.create()
        val shipmentToken = transactor.callPrimary { session ->
            dbShipmentFactory.create(session = session, retailerOwnerToken = retailerToken).token
        }

        val response = setSendReminders(
            shipmentToken = shipmentToken,
            request = SetSendRemindersRequest(enableReminders = null),
        )

        assertThat(response.shipment?.sendReminders).isFalse()
    }

    @Test
    fun `unknown shipment token raises an exception`() {
        val fakeToken = Token.generate<SHIPMENT>()

        assertThatThrownBy {
            setSendReminders(
                shipmentToken = fakeToken,
                request = SetSendRemindersRequest(enableReminders = false),
            )
        }.isNotFound()
    }

    private fun setSendReminders(
        shipmentToken: Token<SHIPMENT>,
        request: SetSendRemindersRequest,
    ): SetSendRemindersResponse =
        actionScopedRequestInformationProvider.enteringActionScope {
            action.setSendReminders(
                shipmentToken = shipmentToken,
                request = request,
            )
        }
}
