package com.faire.carts.availability

import com.faire.carts.v2.BrandInvoiceCartChecker
import com.faire.carts.v2.PurchaseOrderCartChecker
import com.faire.common.Token
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.RETAILER
import com.faire.core.env.FakeEnvModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.persistence.Transactor
import com.faire.settings.DefaultSettingsModule
import io.mockk.every
import io.mockk.mockk
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = false)
@TagProductArea(ProductArea.CART)
internal class CartItemAvailabilityResolverTest {
    private val brandInvoiceCartChecker = mockk<BrandInvoiceCartChecker>()
    private val purchaseOrderCartChecker = mockk<PurchaseOrderCartChecker>()
    private val filterService = mockk<CartItemUnavailableFilterService>()
    private val transactor = mockk<Transactor>()

    @MiskTestModule
    private val module = object : KAbstractModule() {
        override fun configure() {
            install(FakeEnvModule)
            install(DefaultSettingsModule())
            bind<BrandInvoiceCartChecker>().toInstance(brandInvoiceCartChecker)
            bind<PurchaseOrderCartChecker>().toInstance(purchaseOrderCartChecker)
            bind<CartItemUnavailableFilterService>().toInstance(filterService)
            bind<Transactor>().toInstance(transactor)
        }
    }

    @Inject
    private lateinit var resolver: CartItemAvailabilityResolver

    private val cartToken = Token.generate<CART>()
    private val retailerToken = Token.generate<RETAILER>()
    private val productOptionToken = Token.generate<PRODUCT_OPTION>()

    @BeforeEach
    fun setup() {
        every { brandInvoiceCartChecker.isCartForBrandInvoice(any()) } returns false
        every { purchaseOrderCartChecker.isCartForPurchaseOrder(any()) } returns false
        every {
            filterService.getFilter(any())
        } returns AvailabilityFilter(
            unavailableProductOptionTokens = setOf(productOptionToken),
            unavailablePrepackTokens = setOf(),
        )
    }

    @Test
    fun `returns NONE for brand-invoice cart`() {
        every { brandInvoiceCartChecker.isCartForBrandInvoice(cartToken) } returns true

        val filter = resolver.resolveForLoadedItems(cartToken, retailerToken, listOf(filterInput()))

        assertThat(filter).isEqualTo(AvailabilityFilter.NONE)
    }

    @Test
    fun `returns NONE for purchase-order cart`() {
        every { purchaseOrderCartChecker.isCartForPurchaseOrder(cartToken) } returns true

        val filter = resolver.resolveForLoadedItems(cartToken, retailerToken, listOf(filterInput()))

        assertThat(filter).isEqualTo(AvailabilityFilter.NONE)
    }

    @Test
    fun `applies filter for regular retailer cart`() {
        val filter = resolver.resolveForLoadedItems(cartToken, retailerToken, listOf(filterInput()))

        assertThat(filter.excludes(productOptionToken, prepackToken = null)).isTrue()
    }

    @Test
    fun `returns NONE when retailerToken is null`() {
        val filter = resolver.resolveForLoadedItems(cartToken, retailerToken = null, filterInputs = listOf(filterInput()))

        assertThat(filter).isEqualTo(AvailabilityFilter.NONE)
    }

    @Test
    fun `returns NONE for empty filterInputs`() {
        val filter = resolver.resolveForLoadedItems(cartToken, retailerToken, listOf())

        assertThat(filter).isEqualTo(AvailabilityFilter.NONE)
    }

    private fun filterInput(): CartItemAvailabilityFilterInput = FilterInputData(
        cartItemToken = Token.generate<CART_ITEM>(),
        productOptionToken = productOptionToken,
        productToken = Token.generate<PRODUCT>(),
        productCollectionToken = null,
    )
}
