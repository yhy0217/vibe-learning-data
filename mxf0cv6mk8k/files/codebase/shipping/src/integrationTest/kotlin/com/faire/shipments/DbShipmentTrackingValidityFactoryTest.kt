package com.faire.shipments

import com.faire.common.Token
import com.faire.common.TokenType.SHIPMENT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.ShipmentTrackingValidity
import com.faire.proto.shipping.api.ShipmentTracker.ShipmentTrackingCarrier
import com.faire.shipping.TestShippingAppModule
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SHIPPING)
@MiskTest(startService = true)
internal class DbShipmentTrackingValidityFactoryTest {
    @MiskTestModule
    private val module = TestShippingAppModule()

    @Inject
    private lateinit var dbShipmentTrackingValidityFactory: DbShipmentTrackingValidity.Factory

    @Inject
    private lateinit var transactor: Transactor

    @Test
    fun `entity is persisted across transactions`() {
        val shipmentToken = Token.generate<SHIPMENT>()
        val trackingCode = "1Z999AA10123456784"
        val carrier = ShipmentTrackingCarrier.UPS
        val validationResult = ShipmentTrackingValidity.VALID
        val vendorErrorCode = "ERR001"

        transactor.callPrimary { session ->
            dbShipmentTrackingValidityFactory.create(
                session = session,
                shipmentToken = shipmentToken,
                trackingCode = trackingCode,
                carrier = carrier,
                validationResult = validationResult,
                vendorErrorCode = vendorErrorCode,
            )
        }

        transactor.callPrimaryReadOnly { session ->
            val dbEntity = session.createYawnCriteria(DbShipmentTrackingValidityTable).uniqueResult()!!
            assertThat(dbEntity.shipmentToken).isEqualTo(shipmentToken)
            assertThat(dbEntity.trackingCode).isEqualTo(trackingCode)
            assertThat(dbEntity.carrier).isEqualTo(carrier)
            assertThat(dbEntity.validationResult).isEqualTo(validationResult)
            assertThat(dbEntity.vendorErrorCode).isEqualTo(vendorErrorCode)
        }
    }

    @Test
    fun `entity is persisted without optional vendorErrorCode`() {
        val shipmentToken = Token.generate<SHIPMENT>()
        val trackingCode = "9400111899223456789012"
        val carrier = ShipmentTrackingCarrier.USPS
        val validationResult = ShipmentTrackingValidity.INVALID_TRACKING_CODE

        transactor.callPrimary { session ->
            dbShipmentTrackingValidityFactory.create(
                session = session,
                shipmentToken = shipmentToken,
                trackingCode = trackingCode,
                carrier = carrier,
                validationResult = validationResult,
            )
        }

        transactor.callPrimaryReadOnly { session ->
            val dbEntity = session.createYawnCriteria(DbShipmentTrackingValidityTable).uniqueResult()!!
            assertThat(dbEntity.shipmentToken).isEqualTo(shipmentToken)
            assertThat(dbEntity.trackingCode).isEqualTo(trackingCode)
            assertThat(dbEntity.carrier).isEqualTo(carrier)
            assertThat(dbEntity.validationResult).isEqualTo(validationResult)
            assertThat(dbEntity.vendorErrorCode).isNull()
        }
    }
}
