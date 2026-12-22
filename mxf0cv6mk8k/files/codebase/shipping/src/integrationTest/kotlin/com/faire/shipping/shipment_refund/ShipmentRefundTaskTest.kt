package com.faire.shipping.shipment_refund

import com.faire.address.AddressFixtures
import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.SHIPMENT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.proto.easypost.EasyPostShipment.RefundStatus
import com.faire.proto.iso3166.ISO3166Alpha3.FRA
import com.faire.proto.iso3166.ISO3166Alpha3.USA
import com.faire.proto.measurements.Dimension
import com.faire.proto.measurements.DistanceUnit
import com.faire.proto.measurements.MassUnit
import com.faire.proto.measurements.Weight
import com.faire.proto.shipping.Parcel
import com.faire.settings.SettingsMutator
import com.faire.settings.ShipWithFaireSetting.SHIP_WITH_FAIRE_ENABLED_FROM_COUNTRIES
import com.faire.shipments.ShipWithFaireTestHelper
import com.faire.shipments.ShipmentCarrier
import com.faire.shipments.addresses.data.ExpandedAddress
import com.faire.shipping.TestShippingAppModule
import com.faire.shipping.persistence.queries.ShippingShipmentQueries
import com.faire.tasks.TestTaskRunner
import com.faire.test.RunJobs
import com.faire.vendor.easypost.FakeEasyPostServiceApi
import com.faire.vendor.easypost.FakeEasyPostServiceApi.EasyPostShippingRate
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

@TagProductArea(ProductArea.SHIPPING)
@MiskTest(startService = true)
internal class ShipmentRefundTaskTest {
    @MiskTestModule
    private val module = TestShippingAppModule()

    @Inject
    private lateinit var shipWithFaireTestHelper: ShipWithFaireTestHelper

    @Inject
    private lateinit var easyPostServiceApi: FakeEasyPostServiceApi

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var taskRunner: TestTaskRunner

    private val brandToken = Token.generate<BRAND>()
    private val originAddressToken = Token.generate<ADDRESS>()
    private val destinationAddressToken = Token.generate<ADDRESS>()

    @BeforeEach
    fun setup() {
        settingsMutator.writeSingleValue(SHIP_WITH_FAIRE_ENABLED_FROM_COUNTRIES, listOf(USA, FRA))
        easyPostServiceApi.setEasypostShippingRates(
            listOf(
                EasyPostShippingRate(
                    carrier = "UPS",
                    rate = 10_00L,
                    listRate = 20_00L,
                    retailRate = 30_00L,
                    currencyUnit = CurrencyUnit.USD,
                ),
            ),
        )
    }

    @Test
    @RunJobs
    fun `shipment refund requested after cancelled`() {
        val shipmentTokens = purchaseAndCancelShipment()
        clock.advance(2, TimeUnit.DAYS)
        val versionBeforeRefund = transactor.callPrimaryReadOnly { session ->
            ShippingShipmentQueries.findByTokens(session, shipmentTokens).single().version
        }

        taskRunner.runTask<ShipmentRefundTask>()

        transactor.callPrimaryReadOnly { session ->
            with(ShippingShipmentQueries.findByTokens(session, shipmentTokens).single()) {
                assertThat(easyPostShipment?.refundStatus).isEqualTo(RefundStatus.submitted)
                assertThat(version).isGreaterThan(versionBeforeRefund)
            }
        }
    }

    @Test
    @RunJobs
    fun `UPS DAP shipment can be refunded`() {
        val shipmentTokens = purchaseAndCancelShipment(provider = ShipmentCarrier.UPS_DAP)
        clock.advance(2, TimeUnit.DAYS)

        taskRunner.runTask<ShipmentRefundTask>()

        transactor.callPrimaryReadOnly { session ->
            val shipment = ShippingShipmentQueries.findByTokens(session, shipmentTokens).single()
            assertThat(shipment.provider).isEqualTo(ShipmentCarrier.UPS_DAP)
            assertThat(shipment.easyPostShipment?.refundStatus).isEqualTo(RefundStatus.submitted)
        }
    }

    @Test
    @RunJobs
    fun `refund status not set on easy post api error`() {
        val shipmentTokens = purchaseAndCancelShipment()
        easyPostServiceApi.failNextRefundShipment("testing")
        clock.advance(2, TimeUnit.DAYS)
        val versionBeforeRefund = transactor.callPrimaryReadOnly { session ->
            ShippingShipmentQueries.findByTokens(session, shipmentTokens).single().version
        }

        taskRunner.runTask<ShipmentRefundTask>()

        transactor.callPrimaryReadOnly { session ->
            with(ShippingShipmentQueries.findByTokens(session, shipmentTokens).single()) {
                assertThat(easyPostShipment?.refundStatus).isNull()
                assertThat(version).isEqualTo(versionBeforeRefund)
            }
        }
    }

    @Test
    @RunJobs
    fun `shipment refund not requested when ordered over 30 days ago`() {
        val shipmentTokens = purchaseAndCancelShipment()
        clock.advance(40, TimeUnit.DAYS)

        taskRunner.runTask<ShipmentRefundTask>()

        transactor.callPrimaryReadOnly { session ->
            val shipment = ShippingShipmentQueries.findByTokens(session, shipmentTokens).single()
            assertThat(shipment.easyPostShipment?.refundStatus).isNull()
        }
    }

    @Test
    @RunJobs
    fun `shipments do not retry refunding if they cannot be refunded`() {
        val shipmentTokens = purchaseAndCancelShipment()
        easyPostServiceApi.failNextRefundShipment(
            message = "Unable to request refund. The parcel has been shipped.",
            code = "SHIPMENT.REFUND.UNAVAILABLE",
        )
        clock.advance(2, TimeUnit.DAYS)

        taskRunner.runTask<ShipmentRefundTask>()

        transactor.callPrimaryReadOnly { session ->
            val shipment = ShippingShipmentQueries.findByTokens(session, shipmentTokens).single()
            assertThat(shipment.easyPostShipment?.refundStatus).isEqualTo(RefundStatus.rejected)
        }

        taskRunner.runTask<ShipmentRefundTask>()

        transactor.callPrimaryReadOnly { session ->
            val shipment = ShippingShipmentQueries.findByTokens(session, shipmentTokens).single()
            assertThat(shipment.easyPostShipment?.refundStatus).isEqualTo(RefundStatus.rejected)
        }
    }

    private fun purchaseAndCancelShipment(provider: ShipmentCarrier? = null): List<Token<SHIPMENT>> {
        val shipmentTokens = purchaseShippingLabel()
        transactor.callPrimary { session ->
            ShippingShipmentQueries.findByTokens(session, shipmentTokens).forEach { shipment ->
                shipment.cancelledAt = clock.currentDateTime()
                if (provider != null) {
                    shipment.provider = provider
                }
                session.update(shipment)
            }
        }
        return shipmentTokens
    }

    private fun purchaseShippingLabel(): List<Token<SHIPMENT>> {
        val rate = shipWithFaireTestHelper.getShipWithFaireShippingRates(
            brandToken = brandToken,
            parcels = listOf(regularParcel),
            fromAddress = usFromAddress,
            toAddress = retailerToAddress,
        ).rates.first()
        val buyResult = shipWithFaireTestHelper.buyShipWithFaireShippingRate(
            brandToken = brandToken,
            rate = rate,
            originAddressToken = originAddressToken,
            destinationAddressToken = destinationAddressToken,
        )
        return buyResult.shipmentEvents.map { it.token }
    }

    private val usFromAddress = ExpandedAddress(
        address = AddressFixtures.USA_ADDRESS_NEW_YORK,
        company = "Test",
        email = null,
        phoneNumber = null,
    )

    private val retailerToAddress = ExpandedAddress(
        address = AddressFixtures.USA_ADDRESS_BOSTON,
        company = "Test",
        email = null,
        phoneNumber = null,
    )

    private val regularParcel = Parcel(
        dimension = Dimension(length = 12.0, width = 12.0, height = 12.0, unit = DistanceUnit.INCHES),
        weight = Weight(weightValue = 50.0, weightUnit = MassUnit.POUNDS),
    )
}
