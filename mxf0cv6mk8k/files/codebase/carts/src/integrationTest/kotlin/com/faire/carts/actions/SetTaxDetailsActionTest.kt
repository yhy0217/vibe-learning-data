package com.faire.carts.actions

import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.persistence.DbCartItemTable
import com.faire.carts.persistence.DbTaxDetailTable
import com.faire.carts.retailers.RetailerUserTester
import com.faire.carts.singleAddedItemToken
import com.faire.carts.test.ProductBuilder
import com.faire.common.Token
import com.faire.common.TokenType.TAX_DETAIL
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
import org.junit.jupiter.api.Test
import com.faire.carts.proto.TaxDetail as TaxDetailProto

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class SetTaxDetailsActionTest {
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

    @Test
    fun `DbTaxDetails are synced or created`() {
        val retailerUser = retailerUserTesterFactory.create()
        val brand = testSetupHelper.createBrand(firstOrderMinimumAmountCents = 50_00L)
        val product = productBuilderProvider.get().build(brand)

        val response = retailerUser.addToCart(product)
        val cartItemToken = response.singleAddedItemToken()

        val taxDetail1Token = Token.generate<TAX_DETAIL>()
        val taxDetail1 = TaxDetailProto(
            token = taxDetail1Token.id,
            sourceVersion = 0L,
            taxableValue = moneyOf(100, CurrencyUnit.USD),
            amount = moneyOf(200, CurrencyUnit.USD),
        )
        val taxDetail2 = TaxDetailProto(
            token = Token.generate<TAX_DETAIL>().id,
            sourceVersion = 0L,
            name = "taxDetail2",
            taxableValue = moneyOf(500, CurrencyUnit.USD),
            amount = moneyOf(1000, CurrencyUnit.USD),
        )

        // Add taxDetail1.
        retailerUser.setTaxDetails(mapOf(cartItemToken to listOf(taxDetail1)))

        transactor.callPrimaryReadOnly { session ->
            val dbCartItem = session.createYawnCriteria(DbCartItemTable) { cartItems ->
                addEq(cartItems.token, cartItemToken)
            }.uniqueResult()!!
            assertThat(dbCartItem.cartItemTaxDetails.map { it.cid.taxDetailToken.id })
                .containsExactlyInAnyOrder(taxDetail1.token)

            // Verify brandToken is synced from cart item
            val dbTaxDetail = session.createYawnCriteria(DbTaxDetailTable) { taxDetails ->
                addEq(taxDetails.token, taxDetail1Token)
            }.uniqueResult()!!
            assertThat(dbTaxDetail.brandToken).isEqualTo(brand.token)
        }

        // Update taxDetail1, and add taxDetail2.
        retailerUser.setTaxDetails(
            mapOf(
                cartItemToken to listOf(
                    taxDetail2,
                    taxDetail1.copy(
                        sourceVersion = 1L,
                        amount = moneyOf(250, CurrencyUnit.USD),
                    ),
                ),
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            val dbCartItem = session.createYawnCriteria(DbCartItemTable) { cartItems ->
                addEq(cartItems.token, cartItemToken)
            }.uniqueResult()!!
            assertThat(dbCartItem.cartItemTaxDetails.map { it.cid.taxDetailToken.id })
                .containsExactlyInAnyOrder(taxDetail1.token, taxDetail2.token)
        }
    }
}
