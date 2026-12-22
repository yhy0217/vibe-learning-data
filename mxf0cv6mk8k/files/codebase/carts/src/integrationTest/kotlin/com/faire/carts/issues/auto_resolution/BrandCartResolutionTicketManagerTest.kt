package com.faire.carts.issues.auto_resolution

import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.actions.CreateBrandInvoiceCartAction
import com.faire.carts.persistence.CartQueries
import com.faire.carts.persistence.DbBrandCartTable
import com.faire.carts.proto.CreateBrandInvoiceCartRequest
import com.faire.carts.retailers.RetailerUserTester
import com.faire.carts.test.BrandUserTester
import com.faire.carts.test.ProductBuilder
import com.faire.common.Token
import com.faire.common.TokenType.BRAND_CART
import com.faire.common.TokenType.CART
import com.faire.common.filterNotNullValues
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.products.inventory.InventoryQuantity.Quantity
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class BrandCartResolutionTicketManagerTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var brandCartResolutionTicketManager: BrandCartResolutionTicketManager

    @Inject
    private lateinit var createBrandInvoiceCartAction: CreateBrandInvoiceCartAction

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var transactor: Transactor

    private lateinit var brandCartTokens: List<Token<BRAND_CART>>
    private lateinit var retailer: RetailerUserTester

    @BeforeEach
    fun setup() {
        retailer = retailerUserTesterFactory.create()

        repeat(2) {
            val brand = testSetupHelper.createBrand()
            val product = productBuilderProvider.get().build(brand)

            retailer.addToCart(product)
        }

        brandCartTokens = retailer.getCart().brandCarts.map { it.token!!.toToken() }
    }

    @Test
    fun `can create tickets for multiple brand carts`() {
        brandCartResolutionTicketManager.createTicketsForBrandCarts(brandCartTokens)
        val versions = brandCartTokens.mapNotNull { brandCartResolutionTicketManager.getTicketVersion(it) }
        assertThat(versions).hasSize(brandCartTokens.size)
    }

    @Test
    fun `can update existing tickets for brand carts`() {
        fun assertVersionsByToken(expectedVersion: Long) {
            val versionsByTokens = brandCartTokens
                .associateWith { brandCartResolutionTicketManager.getTicketVersion(it) }
                .filterNotNullValues()
            assertThat(versionsByTokens).hasSize(brandCartTokens.size)
            assertThat(versionsByTokens.values.toSet()).containsExactly(expectedVersion)
        }

        brandCartResolutionTicketManager.createTicketsForBrandCarts(brandCartTokens)
        assertVersionsByToken(0L)

        brandCartResolutionTicketManager.createTicketsForBrandCarts(brandCartTokens)
        assertVersionsByToken(1L)

        brandCartResolutionTicketManager.createTicketsForBrandCarts(brandCartTokens)
        assertVersionsByToken(2L)
    }

    @Test
    fun `can delete a ticket for a brand cart`() {
        brandCartResolutionTicketManager.createTicketsForBrandCarts(brandCartTokens)
        val brandCartTokenForDeletion = brandCartTokens.first()
        val versionForDeletion = brandCartResolutionTicketManager.getTicketVersion(brandCartTokenForDeletion)

        brandCartResolutionTicketManager.deleteTicket(brandCartTokenForDeletion, versionForDeletion!!)

        assertThat(brandCartResolutionTicketManager.getTicketVersion(brandCartTokenForDeletion)).isNull()
    }

    @Test
    fun `will not delete a ticket if given the wrong version`() {
        brandCartResolutionTicketManager.createTicketsForBrandCarts(brandCartTokens)
        brandCartResolutionTicketManager.createTicketsForBrandCarts(brandCartTokens)
        val brandCartTokenForDeletion = brandCartTokens.first()

        brandCartResolutionTicketManager.deleteTicket(brandCartTokenForDeletion, version = 0L)

        // 0 -> 1 for two ticket insertion attempts, so we failed to delete
        assertThat(brandCartResolutionTicketManager.getTicketVersion(brandCartTokenForDeletion)).isEqualTo(1)
    }

    @Test
    fun `will not create ticket for brand invoice carts`() {
        val brand = testSetupHelper.createBrand()
        val brandUser = brandUserTesterFactory.create(brandToken = brand.token)
        val product = productBuilderProvider.get().build(brand)
        val request = CreateBrandInvoiceCartRequest(
            retailerToken = retailer.retailerToken.id,
            brandToken = brand.token.id,
            cartToken = Token.generate<CART>().id,
        )
        val cartToken = createBrandInvoiceCartAction.CreateBrandInvoiceCart(request).cartToken!!.toToken<CART>()
        testSetupHelper.createBrandInvoice(brand.token, retailer.retailerToken, cartToken)
        val productOption = product.options.single()
        brandUser.addToBrandInvoiceCart(cartToken, product.productEvent, productOption)

        testSetupHelper.setProductOptionAvailableQuantity(productOption, Quantity.Zero)

        val brandCartToken = transactor.callPrimaryReadOnly { session ->
            session.createYawnProjectedCriteria(DbBrandCartTable) { brandCarts ->
                addEq(brandCarts.cartToken, cartToken)
                project(brandCarts.token)
            }.uniqueResult()!!
        }

        brandCartResolutionTicketManager.createTicketsForBrandCarts(setOf(brandCartToken))

        assertThat(brandCartResolutionTicketManager.getTicketVersion(brandCartToken)).isNull()
    }

    @Test
    fun `will not create ticket for purchase order carts`() {
        transactor.callPrimary { session ->
            val dbCart = CartQueries.findByToken(session, retailer.cartToken)
            dbCart.isForPurchaseOrder = true
        }

        brandCartResolutionTicketManager.createTicketsForBrandCarts(brandCartTokens)

        for (brandCartToken in brandCartTokens) {
            assertThat(brandCartResolutionTicketManager.getTicketVersion(brandCartToken)).isNull()
        }
    }
}
