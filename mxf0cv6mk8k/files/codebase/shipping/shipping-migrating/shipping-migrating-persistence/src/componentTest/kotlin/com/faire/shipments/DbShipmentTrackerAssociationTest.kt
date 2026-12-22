package com.faire.shipments

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.get
import com.faire.shipping.TestShippingAppModule
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SHIPPING)
@MiskTest(startService = true)
internal class DbShipmentTrackerAssociationTest {
    @MiskTestModule
    private val module = TestShippingAppModule()

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var factory: DbShipmentTrackerAssociation.Factory

    @Test
    fun `creating DbShipmentTrackerAssociation persists and can be queried by fields`() {
        val created = transactor.callPrimary { session ->
            factory.create(
                session = session,
                carrier = "FEDEX",
                masterTrackingCode = "M123456789",
                childTrackingCode = "C987654321",
            )
        }

        assertThat(created.id).isNotNull()
        assertThat(created.version).isEqualTo(0)
        assertThat(created.carrier).isEqualTo("FEDEX")
        assertThat(created.masterTrackingCode).isEqualTo("M123456789")
        assertThat(created.childTrackingCode).isEqualTo("C987654321")

        transactor.callPrimaryReadOnly { session ->
            val byId = session.get<DbShipmentTrackerAssociation>(created.id)
            assertThat(byId).isNotNull()
            assertThat(byId!!.carrier).isEqualTo("FEDEX")

            val byMaster = findByMasterTrackingCode(session, "M123456789")
            assertThat(byMaster.map { it.id }).contains(created.id)

            val byCarrier = findByCarrier(session, "FEDEX")
            assertThat(byCarrier.map { it.id }).contains(created.id)
        }
    }

    private fun findByMasterTrackingCode(session: ReadSession, code: String): List<DbShipmentTrackerAssociation> {
        return session.createYawnCriteria(DbShipmentTrackerAssociationTable) { associations ->
            addEq(associations.masterTrackingCode, code)
        }.list()
    }

    private fun findByCarrier(session: ReadSession, carrier: String): List<DbShipmentTrackerAssociation> {
        return session.createYawnCriteria(DbShipmentTrackerAssociationTable) { associations ->
            addEq(associations.carrier, carrier)
        }.list()
    }
}
