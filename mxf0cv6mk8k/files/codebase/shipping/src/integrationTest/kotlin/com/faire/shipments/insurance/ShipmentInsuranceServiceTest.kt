package com.faire.shipments.insurance

import com.faire.api.isBadRequest
import com.faire.common.Money
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.bpsToRate
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.persistence.Transactor
import com.faire.proto.currency.CurrencyUnit
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.ShipmentInsurancePurchaseAttemptStatusEnum.ShipmentInsurancePurchaseAttemptStatus
import com.faire.proto.easypost.EasyPostError
import com.faire.proto.easypost.EasyPostUserType
import com.faire.proto.shipping.ShipmentInsurance
import com.faire.proto.shipping.api.ShipmentInsuranceRate
import com.faire.shipments.ShipmentInsurancePurchaseAttemptQueries
import com.faire.shipping.TestShippingCrdbAppModule
import com.faire.shipping.persistence.entities.DbShippingShipment
import com.faire.shipping.persistence.queries.ShippingShipmentQueries
import com.faire.vendor.easypost.FakeEasyPostServiceApi
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.SHIPPING)
internal class ShipmentInsuranceServiceTest {
    @MiskTestModule
    private val module = TestShippingCrdbAppModule()

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var realShipmentInsuranceService: RealShipmentInsuranceService

    @Inject
    private lateinit var easyPostServiceApi: FakeEasyPostServiceApi

    @Inject
    private lateinit var dbShipmentFactory: DbShippingShipment.Factory

    private val brandToken = Token.generate<TokenType.BRAND>()

    @Test
    fun `should be able to get an insurance rate`() {
        val shipmentInsuranceRate = realShipmentInsuranceService.getShipmentInsuranceRate(
            grossBrandTotal = moneyOf(100_00L, CurrencyUnit.USD),
        )

        // 100 BPS is the combined insurance fee of Faire and the insurance provider
        // See FAIRE_INSURANCE_FEE_BPS and EASYPOST_INSURANCE_FEE_BPS
        val insuranceFeeBps = 100
        val expectedInsuranceCostMinor = Money.multiply(
            100_00L,
            insuranceFeeBps.toLong().bpsToRate(),
        )
        val expectedInsuranceRate = ShipmentInsuranceRate(
            moneyOf(expectedInsuranceCostMinor, CurrencyUnit.USD),
        )

        assertThat(shipmentInsuranceRate).isEqualTo(expectedInsuranceRate)
    }

    @Test
    fun `should be able to get an insurance rate in GBP for a UK brand`() {
        val shipmentInsuranceRate = realShipmentInsuranceService.getShipmentInsuranceRate(
            grossBrandTotal = moneyOf(100_00L, CurrencyUnit.GBP),
        )

        // 100 BPS is the combined insurance fee of Faire and the insurance provider
        // See FAIRE_INSURANCE_FEE_BPS and EASYPOST_INSURANCE_FEE_BPS
        val insuranceFeeBps = 100
        val expectedInsuranceCostMinor = Money.multiply(
            100_00L,
            insuranceFeeBps.toLong().bpsToRate(),
        )
        val expectedInsuranceRate = ShipmentInsuranceRate(
            moneyOf(expectedInsuranceCostMinor, CurrencyUnit.GBP),
        )
        assertThat(shipmentInsuranceRate).isEqualTo(expectedInsuranceRate)
    }

    @Test
    fun `should return the minimum fee for the insurance rate`() {
        val shipmentInsuranceRate = realShipmentInsuranceService.getShipmentInsuranceRate(
            grossBrandTotal = moneyOf(10_00L, CurrencyUnit.USD),
        )

        // 100 cents is the combined minimum fee of Faire and the insurance provider
        // See FAIRE_INSURANCE_FEE_MINIMUM_AMOUNT_MINOR and EASYPOST_INSURANCE_FEE_MINIMUM_AMOUNT_MINOR
        val expectedInsuranceCostMinor = 100
        val expectedInsuranceRate = ShipmentInsuranceRate(
            moneyOf(expectedInsuranceCostMinor.toLong(), CurrencyUnit.USD),
        )
        assertThat(shipmentInsuranceRate).isEqualTo(expectedInsuranceRate)
    }

    @Test
    fun `quotes the insurance rate as the sum of the per-package rates`() {
        val shipmentInsuranceRate = realShipmentInsuranceService.getShipmentInsuranceRate(
            grossBrandTotal = moneyOf(220_00L, CurrencyUnit.USD),
            packageValueByVendorReference = mapOf(
                "s_1" to moneyOf(100_00L, CurrencyUnit.USD),
                "s_2" to moneyOf(120_00L, CurrencyUnit.USD),
            ),
        )

        // 1% of $100 is $1.00 and 1% of $120 is $1.20, neither of which is floored
        assertThat(shipmentInsuranceRate).isEqualTo(ShipmentInsuranceRate(moneyOf(2_20L, CurrencyUnit.USD)))
    }

    @Test
    fun `quotes the minimum fee once per package rather than once per order`() {
        val shipmentInsuranceRate = realShipmentInsuranceService.getShipmentInsuranceRate(
            grossBrandTotal = moneyOf(119_85L, CurrencyUnit.USD),
            packageValueByVendorReference = mapOf(
                "s_1" to moneyOf(39_95L, CurrencyUnit.USD),
                "s_2" to moneyOf(39_95L, CurrencyUnit.USD),
                "s_3" to moneyOf(39_95L, CurrencyUnit.USD),
            ),
        )

        // 1% of each $39.95 package is $0.40, so each package is floored to the $1.00 minimum. Quoting 1% of the
        // $119.85 order would have shown $1.20, less than the $3.00 the order is actually charged.
        assertThat(shipmentInsuranceRate).isEqualTo(ShipmentInsuranceRate(moneyOf(3_00L, CurrencyUnit.USD)))
    }

    @Test
    fun `quotes an unevenly split order from the package values rather than the order total`() {
        val shipmentInsuranceRate = realShipmentInsuranceService.getShipmentInsuranceRate(
            grossBrandTotal = moneyOf(200_00L, CurrencyUnit.USD),
            packageValueByVendorReference = mapOf(
                "s_1" to moneyOf(190_00L, CurrencyUnit.USD),
                "s_2" to moneyOf(10_00L, CurrencyUnit.USD),
            ),
        )

        // Brands can redistribute value across packages, which leaves the order total unchanged but changes which
        // packages fall under the minimum: $1.90 for the first package, a floored $1.00 for the second. The split
        // cannot be re-derived from the $200 order total, which would have quoted $2.00 for two even packages.
        assertThat(shipmentInsuranceRate).isEqualTo(ShipmentInsuranceRate(moneyOf(2_90L, CurrencyUnit.USD)))
    }

    @Test
    fun `quoted rate matches what buying insurance for the same packages charges`() {
        val packageValueByVendorReference = mapOf(
            "s_1" to moneyOf(39_95L, CurrencyUnit.USD),
            "s_2" to moneyOf(39_95L, CurrencyUnit.USD),
            "s_3" to moneyOf(39_95L, CurrencyUnit.USD),
        )
        val shipmentTokens = createMultiParcelShipment("s_1", "s_2", "s_3")

        val quotedRate = realShipmentInsuranceService.getShipmentInsuranceRate(
            grossBrandTotal = moneyOf(119_85L, CurrencyUnit.USD),
            packageValueByVendorReference = packageValueByVendorReference,
        )
        val shipmentInsuranceResults = realShipmentInsuranceService.buyShipmentInsurance(
            shipmentTokens = shipmentTokens,
            packageValueByVendorReference = packageValueByVendorReference,
            userType = EasyPostUserType.PARENT_USER,
        )

        assertThat(shipmentInsuranceResults.sumOf { it.costMinor!! })
            .isEqualTo(quotedRate.insuranceCost!!.amountCents)
    }

    @Test
    fun `value of goods insured is stored in the database`() {
        // given a multi-parcel shipment
        val shipmentTokens = createMultiParcelShipment("s_1", "s_2")

        // then the brand purchases insurance for all shipments using vendor reference
        realShipmentInsuranceService.buyShipmentInsurance(
            shipmentTokens = shipmentTokens,
            packageValueByVendorReference = mapOf(
                "s_1" to moneyOf(100_00L, CurrencyUnit.USD),
                "s_2" to moneyOf(120_00L, CurrencyUnit.USD),
            ),
            userType = EasyPostUserType.PARENT_USER,
        )

        // the value of goods is stored for each shipment
        transactor.callPrimaryReadOnly { session ->
            val dbShipments = shipmentTokens.map { shipmentToken ->
                ShippingShipmentQueries.findByToken(session, shipmentToken)
            }

            assertThat(dbShipments.first { it.vendorReference == "s_1" }.valueOfGoods)
                .isEqualTo(moneyOf(100_00L, CurrencyUnit.USD))
            assertThat(dbShipments.first { it.vendorReference == "s_2" }.valueOfGoods)
                .isEqualTo(moneyOf(120_00L, CurrencyUnit.USD))
        }
    }

    @Test
    fun `value of goods insured is stored in the database for child user`() {
        // given a multi-parcel shipment
        val shipmentTokens = createMultiParcelShipment("s_1", "s_2")

        // then the brand purchases insurance for all shipments using vendor reference
        realShipmentInsuranceService.buyShipmentInsurance(
            shipmentTokens = shipmentTokens,
            packageValueByVendorReference = mapOf(
                "s_1" to moneyOf(100_00L, CurrencyUnit.USD),
                "s_2" to moneyOf(120_00L, CurrencyUnit.USD),
            ),
            userType = EasyPostUserType.CHILD_USER,
        )

        // the value of goods is stored for each shipment
        transactor.callPrimaryReadOnly { session ->
            val dbShipments = shipmentTokens.map { shipmentToken ->
                ShippingShipmentQueries.findByToken(session, shipmentToken)
            }

            assertThat(dbShipments.first { it.vendorReference == "s_1" }.valueOfGoods)
                .isEqualTo(moneyOf(100_00L, CurrencyUnit.USD))
            assertThat(dbShipments.first { it.vendorReference == "s_2" }.valueOfGoods)
                .isEqualTo(moneyOf(120_00L, CurrencyUnit.USD))
        }
    }

    @Test
    fun `value of goods cannot be updated after purchasing insurance`() {
        // given a multi-parcel shipment
        val shipmentTokens = createMultiParcelShipment("s_1", "s_2")

        // then the brand purchases insurance for all shipments using vendor reference
        realShipmentInsuranceService.buyShipmentInsurance(
            shipmentTokens = shipmentTokens,
            packageValueByVendorReference = mapOf(
                "s_1" to moneyOf(100_00L, CurrencyUnit.USD),
                "s_2" to moneyOf(120_00L, CurrencyUnit.USD),
            ),
            userType = EasyPostUserType.PARENT_USER,
        )

        // the brand attempts to unsure again after successfully insuring
        realShipmentInsuranceService.buyShipmentInsurance(
            shipmentTokens = shipmentTokens,
            packageValueByVendorReference = mapOf(
                "s_1" to moneyOf(200_00L, CurrencyUnit.USD),
                "s_2" to moneyOf(220_00L, CurrencyUnit.USD),
            ),
            userType = EasyPostUserType.PARENT_USER,
        )

        // the value of goods is still set to the initial value of goods
        transactor.callPrimaryReadOnly { session ->
            val dbShipments = shipmentTokens.map { shipmentToken ->
                ShippingShipmentQueries.findByToken(session, shipmentToken)
            }

            assertThat(dbShipments.first { it.vendorReference == "s_1" }.valueOfGoods)
                .isEqualTo(moneyOf(100_00L, CurrencyUnit.USD))
            assertThat(dbShipments.first { it.vendorReference == "s_2" }.valueOfGoods)
                .isEqualTo(moneyOf(120_00L, CurrencyUnit.USD))
        }
    }

    @Test
    fun `insurance throws an error when vendor reference does not exist for shipments`() {
        // given a shipment has been purchased
        val shipmentTokens = createMultiParcelShipment("s_1")

        // then insurance cannot be purchased if the vendor reference does not exist
        assertThatThrownBy {
            realShipmentInsuranceService.buyShipmentInsurance(
                shipmentTokens = shipmentTokens,
                packageValueByVendorReference = mapOf(
                    "s_3" to moneyOf(100_00L, CurrencyUnit.USD),
                    "s_4" to moneyOf(100_00L, CurrencyUnit.USD),
                ),
                userType = EasyPostUserType.PARENT_USER,
            )
        }.isBadRequest("Could not find shipment references: s_3, s_4")
    }

    @Test
    fun `insurance throws an error when vendor insured value does not match brand currency`() {
        // given a shipment has been purchased
        val shipmentTokens = createMultiParcelShipment("s_1")

        // then insurance cannot be purchased if the currency of the insured value does not match the brand's currency
        assertThatThrownBy {
            realShipmentInsuranceService.buyShipmentInsurance(
                shipmentTokens = shipmentTokens,
                packageValueByVendorReference = mapOf("s_1" to moneyOf(100_00L, CurrencyUnit.EUR)),
                userType = EasyPostUserType.PARENT_USER,
            )
        }.isBadRequest("Package value currency must match brand's currency")
    }

    @Test
    fun `insurance throws an error when vendor insured value is null`() {
        // given a shipment has been purchased
        val shipmentTokens = createMultiParcelShipment("s_1")

        // then insurance cannot be purchased if the insured value is null
        assertThatThrownBy {
            realShipmentInsuranceService.buyShipmentInsurance(
                shipmentTokens = shipmentTokens,
                packageValueByVendorReference = mapOf("s_1" to FaireMoney(amountCents = null, currency = CurrencyUnit.USD.name)),
                userType = EasyPostUserType.PARENT_USER,
            )
        }.isBadRequest("Package value must have an amount")
    }

    @Test
    fun `insurance throws an error when vendor insured value is zero`() {
        // given a shipment has been purchased
        val shipmentTokens = createMultiParcelShipment("s_1")

        // then insurance cannot be purchased if the insured value is zero
        assertThatThrownBy {
            realShipmentInsuranceService.buyShipmentInsurance(
                shipmentTokens = shipmentTokens,
                packageValueByVendorReference = mapOf("s_1" to moneyOf(0L, CurrencyUnit.USD)),
                userType = EasyPostUserType.PARENT_USER,
            )
        }.isBadRequest("Package value must be greater than 0 for all packages")
    }

    @Test
    fun `insurance throws an error when vendor insured value is negative`() {
        // given a shipment has been purchased
        val shipmentTokens = createMultiParcelShipment("s_1")

        // then insurance cannot be purchased if the insured value is less than 0
        assertThatThrownBy {
            realShipmentInsuranceService.buyShipmentInsurance(
                shipmentTokens = shipmentTokens,
                packageValueByVendorReference = mapOf("s_1" to moneyOf(-10_00L, CurrencyUnit.USD)),
                userType = EasyPostUserType.PARENT_USER,
            )
        }.isBadRequest("Package value must be greater than 0 for all packages")
    }

    @Test
    fun `insure multiple shipments based on vendor reference`() {
        // given a multi-parcel shipment
        val shipmentTokens = createMultiParcelShipment("s_1", "s_2")

        // then the brand purchases insurance for all shipments using vendor reference
        val shipmentInsuranceResults = realShipmentInsuranceService.buyShipmentInsurance(
            shipmentTokens = shipmentTokens,
            packageValueByVendorReference = mapOf(
                "s_1" to moneyOf(100_00L, CurrencyUnit.USD),
                "s_2" to moneyOf(120_00L, CurrencyUnit.USD),
            ),
            userType = EasyPostUserType.PARENT_USER,
        )

        // insurance is successfully attributed to the correct shipment by reference with the correct value
        with(shipmentInsuranceResults.single { it.shipmentVendorReference == "s_1" }) {
            assertThat(costMinor).isEqualTo(1_00L)
            assertThat(costCurrency).isEqualTo(CurrencyUnit.USD.toString())
            assertThat(status).isEqualTo(ShipmentInsurance.Status.ACTIVE)
        }

        with(shipmentInsuranceResults.single { it.shipmentVendorReference == "s_2" }) {
            assertThat(costMinor).isEqualTo(1_20L)
            assertThat(costCurrency).isEqualTo(CurrencyUnit.USD.toString())
            assertThat(status).isEqualTo(ShipmentInsurance.Status.ACTIVE)
        }
    }

    @Test
    fun `should fail to purchase insurance when trying to insure a shipment over maximum threshold`() {
        val packageValueOverThreshold = 5_000_00L

        // Fake API makes sure insurance is not available for orders with a total value of $5,000 or more
        // See `buyShipmentInsurance` in FakeEasyPostServiceApi.kt
        val shipmentTokens = createMultiParcelShipment("s_1")

        val response = realShipmentInsuranceService.buyShipmentInsurance(
            shipmentTokens = shipmentTokens,
            packageValueByVendorReference = mapOf(
                "s_1" to moneyOf(packageValueOverThreshold, CurrencyUnit.USD),
            ),
            userType = EasyPostUserType.PARENT_USER,
        )

        TestErrorAppender.removeMessagesContaining("INSURANCE.AMOUNT.ABOVE_MAXIMUM")
        TestErrorAppender.removeMessagesContaining("Error purchasing insurance for shipment")

        assertThat(response.single()).isEqualTo(
            ShipmentInsurance(
                shipmentVendorReference = "s_1",
                provider = ShipmentInsurance.Provider.EASY_POST,
                status = ShipmentInsurance.Status.FAILED,
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            val lastInsurancePurchaseAttemptStatus = getLastInsurancePurchaseAttemptStatus(shipmentTokens.first())

            assertThat(lastInsurancePurchaseAttemptStatus).isEqualTo(ShipmentInsurancePurchaseAttemptStatus.FAILURE)
        }
    }

    @Test
    fun `easypost API failures on the insurance endpoint only fail the related purchase`() {
        // given a multi-parcel shipment
        val shipmentTokens = createMultiParcelShipment("s_1", "s_2")

        // and insurance purchase fails for the first shipment with an unexpected error
        easyPostServiceApi.failNextBuyShipmentInsuranceWithError(
            EasyPostError.Error(
                code = "SHIPMENT.INSURANCE.UNHANDLED_ERROR",
                message = "An error has occurred.",
                errors = listOf(),
            ),
        )
        val insuranceResults = realShipmentInsuranceService.buyShipmentInsurance(
            shipmentTokens = shipmentTokens,
            packageValueByVendorReference = mapOf(
                "s_1" to moneyOf(100_00L, CurrencyUnit.USD),
                "s_2" to moneyOf(120_00L, CurrencyUnit.USD),
            ),
            userType = EasyPostUserType.PARENT_USER,
        )

        // the first insurance creation fails and the second insurance is successful
        with(insuranceResults.single { it.shipmentVendorReference == "s_1" }) {
            assertThat(costMinor).isNull()
            assertThat(costCurrency).isNull()
            assertThat(status).isEqualTo(ShipmentInsurance.Status.FAILED)
        }
        with(insuranceResults.single { it.shipmentVendorReference == "s_2" }) {
            assertThat(costMinor).isEqualTo(1_20L)
            assertThat(costCurrency).isEqualTo(CurrencyUnit.USD.toString())
            assertThat(status).isEqualTo(ShipmentInsurance.Status.ACTIVE)
        }
        val shipmentInsuranceError = TestErrorAppender
            .takeLastMessageContaining("Error purchasing insurance for shipment")
        assertThat(shipmentInsuranceError).isNotNull()

        val loggedEasyPostError = TestErrorAppender.takeLastMessageContaining("SHIPMENT.INSURANCE.UNHANDLED_ERROR")
        assertThat(loggedEasyPostError).isNotNull()
    }

    @Test
    fun `already insured errors from easypost are handled as successes and are persisted`() {
        // given a multi-parcel shipment
        val shipmentTokens = createMultiParcelShipment("s_1", "s_2")

        // purchasing insurance a second time does not produce an error but does not call EasyPost
        easyPostServiceApi.failNextBuyShipmentInsuranceWithError(
            EasyPostError.Error(
                code = "SHIPMENT.INSURANCE.ALREADY_PURCHASED",
                message = "The shipment is already insured.",
                errors = listOf(),
            ),
        )
        val insuranceResults = realShipmentInsuranceService.buyShipmentInsurance(
            shipmentTokens = shipmentTokens,
            packageValueByVendorReference = mapOf(
                "s_1" to moneyOf(100_00L, CurrencyUnit.USD),
                "s_2" to moneyOf(120_00L, CurrencyUnit.USD),
            ),
            userType = EasyPostUserType.PARENT_USER,
        )

        // package 1 records as successfully insured and package 2 is also insured
        with(insuranceResults.single { it.shipmentVendorReference == "s_1" }) {
            assertThat(costMinor).isEqualTo(1_00L)
            assertThat(costCurrency).isEqualTo(CurrencyUnit.USD.toString())
            assertThat(status).isEqualTo(ShipmentInsurance.Status.ACTIVE)
        }
        with(insuranceResults.single { it.shipmentVendorReference == "s_2" }) {
            assertThat(costMinor).isEqualTo(1_20L)
            assertThat(costCurrency).isEqualTo(CurrencyUnit.USD.toString())
            assertThat(status).isEqualTo(ShipmentInsurance.Status.ACTIVE)
        }
        assertThat(TestErrorAppender.takeLastMessageContaining("SHIPMENT.INSURANCE.ALREADY_PURCHASED")).isNotNull()

        // results are stored in the database with the failed insurance data backfilled
        transactor.callPrimaryReadOnly { session ->
            val dbShipments = shipmentTokens.map { shipmentToken ->
                ShippingShipmentQueries.findByToken(session, shipmentToken)
            }

            assertThat(dbShipments.first { it.vendorReference == "s_1" }.valueOfGoods)
                .isEqualTo(moneyOf(100_00L, CurrencyUnit.USD))
            assertThat(dbShipments.first { it.vendorReference == "s_2" }.valueOfGoods)
                .isEqualTo(moneyOf(120_00L, CurrencyUnit.USD))
        }

        // successful insurance is recorded for both shipments
        assertThat(shipmentTokens).allMatch { shipmentToken ->
            getLastInsurancePurchaseAttemptStatus(shipmentToken) == ShipmentInsurancePurchaseAttemptStatus.SUCCESS
        }
    }

    private fun createMultiParcelShipment(
        vararg vendorReferences: String,
    ): List<Token<TokenType.SHIPMENT>> {
        return transactor.callPrimary { session ->
            vendorReferences.mapIndexed { index, vendorReference ->
                dbShipmentFactory.create(
                    session = session,
                    vendorReference = vendorReference,
                    easyPostShipmentId = "shp_${index + 1}",
                    brandOwnerToken = brandToken,
                ).token
            }
        }
    }

    private fun getLastInsurancePurchaseAttemptStatus(
        shipmentToken: Token<TokenType.SHIPMENT>,
    ): ShipmentInsurancePurchaseAttemptStatus? {
        return transactor.callPrimaryReadOnly { session ->
            ShipmentInsurancePurchaseAttemptQueries.findByShipmentToken(session, shipmentToken)
                .lastOrNull()
                ?.status
        }
    }
}
