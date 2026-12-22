package com.faire.carts.actions

import com.faire.carts.DutiesAndTaxesType
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.persistence.DbTaxDetailTable
import com.faire.carts.proto.SetBrokerageFeeForBrandCartRequest
import com.faire.carts.proto.TaxDetail
import com.faire.carts.retailers.RetailerUserTester
import com.faire.carts.test.ProductBuilder
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.TAX_DETAIL
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.currency.CurrencyUnit
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class SetBrokerageFeeForBrandCartActionTest {
    @MiskTestModule
    private val module = TestCartsAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var setBrokerageFeeForBrandCartAction: SetBrokerageFeeForBrandCartAction

    @Test
    fun `sets brokerage fee tax details for single brand`() {
        val retailerUser = retailerUserTesterFactory.create()
        val brand = testSetupHelper.createBrand()
        val product = productBuilderProvider.get().build(brand)

        // Add item to create a cart with the brand
        retailerUser.addToCart(product)

        val taxDetail1Token = Token.generate<TAX_DETAIL>()
        val taxDetail1 = TaxDetail(
            token = taxDetail1Token.id,
            sourceVersion = 0L,
            taxType = DutiesAndTaxesType.ESTIMATED_BROKERAGE_FEES,
            name = "Brokerage Fees",
            description = "Estimated brokerage fees",
            taxableValue = moneyOf(100_00L, CurrencyUnit.USD),
            amount = moneyOf(5_00L, CurrencyUnit.USD),
        )

        // Set brokerage fee tax details for the brand
        setBrokerageFeeForBrandCartAction.SetBrokerageFeeForBrandCart(
            SetBrokerageFeeForBrandCartRequest(
                cartToken = retailerUser.cartToken.id,
                brandToken = brand.token.id,
                taxDetails = listOf(taxDetail1),
            ),
        )

        // Verify the tax detail was created with correct cart and brand tokens
        transactor.callPrimaryReadOnly { session ->
            val dbTaxDetail = session.createYawnCriteria(DbTaxDetailTable) { taxDetails ->
                addEq(taxDetails.token, taxDetail1Token)
            }.uniqueResult()!!

            assertThat(dbTaxDetail.brandToken).isEqualTo(brand.token)
            assertThat(dbTaxDetail.cartToken).isEqualTo(retailerUser.cartToken)
            assertThat(dbTaxDetail.taxType).isEqualTo(DutiesAndTaxesType.ESTIMATED_BROKERAGE_FEES)
            assertThat(dbTaxDetail.name).isEqualTo("Brokerage Fees")
            assertThat(dbTaxDetail.description).isEqualTo("Estimated brokerage fees")
            assertThat(dbTaxDetail.amount.amountCents).isEqualTo(5_00L)
            assertThat(dbTaxDetail.taxableValue.amountCents).isEqualTo(100_00L)
        }
    }

    @Test
    fun `updates existing brokerage fee tax details via sourceVersion`() {
        val retailerUser = retailerUserTesterFactory.create()
        val brand = testSetupHelper.createBrand()
        val product = productBuilderProvider.get().build(brand)

        retailerUser.addToCart(product)

        val taxDetailToken = Token.generate<TAX_DETAIL>()

        // Initial tax detail
        val taxDetail1 = TaxDetail(
            token = taxDetailToken.id,
            sourceVersion = 0L,
            taxType = DutiesAndTaxesType.ESTIMATED_BROKERAGE_FEES,
            name = "Brokerage Fees",
            taxableValue = moneyOf(10000, CurrencyUnit.USD),
            amount = moneyOf(500, CurrencyUnit.USD),
        )

        setBrokerageFeeForBrandCartAction.SetBrokerageFeeForBrandCart(
            SetBrokerageFeeForBrandCartRequest(
                cartToken = retailerUser.cartToken.id,
                brandToken = brand.token.id,
                taxDetails = listOf(taxDetail1),
            ),
        )

        // Verify initial state
        transactor.callPrimaryReadOnly { session ->
            val dbTaxDetail = session.createYawnCriteria(DbTaxDetailTable) { taxDetails ->
                addEq(taxDetails.token, taxDetailToken)
            }.uniqueResult()!!
            assertThat(dbTaxDetail.amount.amountCents).isEqualTo(5_00L)
            assertThat(dbTaxDetail.version).isEqualTo(0L)
        }

        // Update with new sourceVersion
        val taxDetailUpdated = TaxDetail(
            token = taxDetailToken.id,
            sourceVersion = 1L,
            taxType = DutiesAndTaxesType.ESTIMATED_BROKERAGE_FEES,
            name = "Brokerage Fees",
            taxableValue = moneyOf(150_00L, CurrencyUnit.USD),
            amount = moneyOf(7_50L, CurrencyUnit.USD),
        )

        setBrokerageFeeForBrandCartAction.SetBrokerageFeeForBrandCart(
            SetBrokerageFeeForBrandCartRequest(
                cartToken = retailerUser.cartToken.id,
                brandToken = brand.token.id,
                taxDetails = listOf(taxDetailUpdated),
            ),
        )

        // Verify updated state
        transactor.callPrimaryReadOnly { session ->
            val dbTaxDetail = session.createYawnCriteria(DbTaxDetailTable) { taxDetails ->
                addEq(taxDetails.token, taxDetailToken)
            }.uniqueResult()!!
            assertThat(dbTaxDetail.amount.amountCents).isEqualTo(7_50L)
            assertThat(dbTaxDetail.taxableValue.amountCents).isEqualTo(150_00L)
            assertThat(dbTaxDetail.version).isEqualTo(1L)
        }
    }

    @Test
    fun `deletes stale brokerage fee tax details when new set is smaller`() {
        val retailerUser = retailerUserTesterFactory.create()
        val brand = testSetupHelper.createBrand()
        val product = productBuilderProvider.get().build(brand)

        retailerUser.addToCart(product)

        val taxDetail1Token = Token.generate<TAX_DETAIL>()
        val taxDetail2Token = Token.generate<TAX_DETAIL>()

        // Create two brokerage fee tax details
        val taxDetail1 = TaxDetail(
            token = taxDetail1Token.id,
            sourceVersion = 0L,
            taxType = DutiesAndTaxesType.ESTIMATED_BROKERAGE_FEES,
            name = "Estimated Brokerage Fees",
            taxableValue = moneyOf(10000, CurrencyUnit.USD),
            amount = moneyOf(500, CurrencyUnit.USD),
        )

        val taxDetail2 = TaxDetail(
            token = taxDetail2Token.id,
            sourceVersion = 0L,
            taxType = DutiesAndTaxesType.GUARANTEED_FEES,
            name = "Guaranteed Brokerage Fees",
            taxableValue = moneyOf(100_00L, CurrencyUnit.USD),
            amount = moneyOf(2_00L, CurrencyUnit.USD),
        )

        setBrokerageFeeForBrandCartAction.SetBrokerageFeeForBrandCart(
            SetBrokerageFeeForBrandCartRequest(
                cartToken = retailerUser.cartToken.id,
                brandToken = brand.token.id,
                taxDetails = listOf(taxDetail1, taxDetail2),
            ),
        )

        // Verify both exist
        transactor.callPrimaryReadOnly { session ->
            val taxDetails = session.createYawnCriteria(DbTaxDetailTable) { table ->
                addEq(table.cartToken, retailerUser.cartToken)
            }.list().filter { it.brandToken?.id == brand.token.id }
            assertThat(taxDetails).hasSize(2)
        }

        // Now set only one tax detail - the other brokerage fee should be deleted
        val taxDetail1Updated = TaxDetail(
            token = taxDetail1Token.id,
            sourceVersion = 1L,
            taxType = DutiesAndTaxesType.ESTIMATED_BROKERAGE_FEES,
            name = "Estimated Brokerage Fees",
            taxableValue = moneyOf(120_00L, CurrencyUnit.USD),
            amount = moneyOf(6_00L, CurrencyUnit.USD),
        )

        setBrokerageFeeForBrandCartAction.SetBrokerageFeeForBrandCart(
            SetBrokerageFeeForBrandCartRequest(
                cartToken = retailerUser.cartToken.id,
                brandToken = brand.token.id,
                taxDetails = listOf(taxDetail1Updated),
            ),
        )

        // Verify only one remains
        transactor.callPrimaryReadOnly { session ->
            val taxDetails = session.createYawnCriteria(DbTaxDetailTable) { table ->
                addEq(table.cartToken, retailerUser.cartToken)
            }.list().filter { it.brandToken?.id == brand.token.id }
            assertThat(taxDetails).hasSize(1)
            assertThat(taxDetails.first().token).isEqualTo(taxDetail1Token)
            assertThat(taxDetails.first().amount.amountCents).isEqualTo(6_00L)
        }
    }

    @Test
    fun `only deletes brokerage fee tax types, not other tax types`() {
        val retailerUser = retailerUserTesterFactory.create()
        val brand = testSetupHelper.createBrand()
        val product = productBuilderProvider.get().build(brand)

        val cartItemToken = retailerUser
            .addToCart(product).brandCarts.first().cartItems.values.first().token!!.toToken<TokenType.CART_ITEM>()

        val cartItemTaxDetailToken = Token.generate<TAX_DETAIL>()

        retailerUser.setTaxDetails(
            mapOf(
                cartItemToken to listOf(
                    TaxDetail(
                        token = cartItemTaxDetailToken.id,
                        taxableValue = moneyOf(20_00L, USD),
                        amount = moneyOf(20_00L, USD),
                        taxType = DutiesAndTaxesType.DUTY,
                        sourceVersion = 1L,
                        name = "MFN Duty",
                        description = "MFN Duty",
                    ),
                ),
            ),
        )

        val brokerageFeeToken = Token.generate<TAX_DETAIL>()
        val guaranteedFeeToken = Token.generate<TAX_DETAIL>()

        // Create brokerage fee and guaranteed fee tax details
        val brokerageFee = TaxDetail(
            token = brokerageFeeToken.id,
            sourceVersion = 0L,
            taxType = DutiesAndTaxesType.ESTIMATED_BROKERAGE_FEES,
            name = "Estimated Brokerage Fees",
            taxableValue = moneyOf(10000, CurrencyUnit.USD),
            amount = moneyOf(500, CurrencyUnit.USD),
        )

        val guaranteedFee = TaxDetail(
            token = guaranteedFeeToken.id,
            sourceVersion = 0L,
            taxType = DutiesAndTaxesType.GUARANTEED_FEES,
            name = "Guaranteed Fees",
            taxableValue = moneyOf(10000, CurrencyUnit.USD),
            amount = moneyOf(200, CurrencyUnit.USD),
        )

        setBrokerageFeeForBrandCartAction.SetBrokerageFeeForBrandCart(
            SetBrokerageFeeForBrandCartRequest(
                cartToken = retailerUser.cartToken.id,
                brandToken = brand.token.id,
                taxDetails = listOf(brokerageFee, guaranteedFee),
            ),
        )

        // Verify both exist
        transactor.callPrimaryReadOnly { session ->
            val taxDetails = session.createYawnCriteria(DbTaxDetailTable) { table ->
                addEq(table.cartToken, retailerUser.cartToken)
                addEq(table.brandToken, brand.token)
            }.list()
            assertThat(taxDetails).hasSize(3)
        }

        // Now set only the estimated brokerage fee - the guaranteed fee should be deleted
        val brokerageFeeUpdated = TaxDetail(
            token = brokerageFeeToken.id,
            sourceVersion = 1L,
            taxType = DutiesAndTaxesType.ESTIMATED_BROKERAGE_FEES,
            name = "Estimated Brokerage Fees",
            taxableValue = moneyOf(12000, CurrencyUnit.USD),
            amount = moneyOf(600, CurrencyUnit.USD),
        )

        setBrokerageFeeForBrandCartAction.SetBrokerageFeeForBrandCart(
            SetBrokerageFeeForBrandCartRequest(
                cartToken = retailerUser.cartToken.id,
                brandToken = brand.token.id,
                taxDetails = listOf(brokerageFeeUpdated),
            ),
        )

        // Verify only the estimated brokerage and cart item tax remains
        transactor.callPrimaryReadOnly { session ->
            val taxDetails = session.createYawnCriteria(DbTaxDetailTable) { table ->
                addEq(table.cartToken, retailerUser.cartToken)
                addEq(table.brandToken, brand.token)
            }.list()
            assertThat(taxDetails).hasSize(2)
            assertThat(taxDetails.map { it.token }).containsExactlyInAnyOrder(brokerageFeeToken, cartItemTaxDetailToken)
        }
    }
}
