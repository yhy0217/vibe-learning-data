package com.faire.carts.producers

import com.faire.carts.CartBrandFixture
import com.faire.carts.producers.PaginatedBrandCartsProducer.PaginatedBrandCartsData
import com.faire.carts.v2.CartBrandLoader
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.proto.carts.BrandCart
import com.faire.proto.carts.BrandCartWithoutItemsField
import io.mockk.every
import io.mockk.mockk
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.containsExactly
import org.junit.jupiter.api.Test

@MiskTest(startService = false)
@TagProductArea(ProductArea.CART)
internal class CartBrandsProducerTest {
    private val cartBrandLoaderStub = mockk<CartBrandLoader>()

    @MiskTestModule
    private val module = object : KAbstractModule() {
        override fun configure() {
            bind<CartBrandLoader>().toInstance(cartBrandLoaderStub)
        }
    }

    @Inject
    private lateinit var cartBrandsProducer: CartBrandsProducer

    @Inject
    private lateinit var cartBrandLoader: CartBrandLoader

    @Test
    fun `produces returns empty map when no cart items exist`() {
        every { cartBrandLoaderStub.loadCartBrands(setOf(), true) } returns mapOf()

        val paginatedBrandCartsData = PaginatedBrandCartsData(
            brandCarts = listOf(),
            nextCursor = null,
            brandTokensWithActiveRemovals = setOf(),
        )
        assertThat(cartBrandsProducer.produces(paginatedBrandCartsData)).isEmpty()
    }

    @Test
    fun `produces returns single brand when one cart item exists`() {
        val brandToken = Token.generate<BRAND>()
        val expectedCartBrand = CartBrandFixture.create(token = brandToken, name = "Test Brand")
        val brandCart = createBrandCartWithoutItemsField(brandToken)
        val paginatedBrandCartsData = PaginatedBrandCartsData(
            brandCarts = listOf(brandCart),
            nextCursor = null,
            brandTokensWithActiveRemovals = setOf(),
        )

        every { cartBrandLoader.loadCartBrands(setOf(brandToken), allowStale = true) } returns mapOf(
            brandToken to expectedCartBrand,
        )

        val result = cartBrandsProducer.produces(paginatedBrandCartsData)

        assertThat(result).hasSize(1)
        assertThat(result[brandToken]).isEqualTo(expectedCartBrand)
    }

    @Test
    fun `produces returns multiple brands when multiple cart items exist`() {
        val brandToken1 = Token.generate<BRAND>()
        val brandToken2 = Token.generate<BRAND>()
        val expectedCartBrand1 = CartBrandFixture.create(token = brandToken1, name = "Brand 1")
        val expectedCartBrand2 = CartBrandFixture.create(token = brandToken2, name = "Brand 2")
        val brandCart1 = createBrandCartWithoutItemsField(brandToken1)
        val brandCart2 = createBrandCartWithoutItemsField(brandToken2)
        val paginatedBrandCartsData = PaginatedBrandCartsData(
            brandCarts = listOf(brandCart1, brandCart2),
            nextCursor = null,
            brandTokensWithActiveRemovals = setOf(),
        )

        every { cartBrandLoader.loadCartBrands(setOf(brandToken1, brandToken2), allowStale = true) } returns mapOf(
            brandToken1 to expectedCartBrand1,
            brandToken2 to expectedCartBrand2,
        )

        val result = cartBrandsProducer.produces(paginatedBrandCartsData)

        assertThat(result).containsExactly(brandToken1 to expectedCartBrand1, brandToken2 to expectedCartBrand2)
    }

    @Test
    fun `produces deduplicates brand tokens from multiple cart items with same brand`() {
        val brandToken = Token.generate<BRAND>()
        val expectedCartBrand = CartBrandFixture.create(token = brandToken, name = "Test Brand")
        val brandCart1 = createBrandCartWithoutItemsField(brandToken)
        val brandCart2 = createBrandCartWithoutItemsField(brandToken)
        val paginatedBrandCartsData = PaginatedBrandCartsData(
            brandCarts = listOf(brandCart1, brandCart2),
            nextCursor = null,
            brandTokensWithActiveRemovals = setOf(),
        )

        every { cartBrandLoader.loadCartBrands(setOf(brandToken), allowStale = true) } returns mapOf(
            brandToken to expectedCartBrand,
        )

        val result = cartBrandsProducer.produces(paginatedBrandCartsData)

        assertThat(result).containsExactly(brandToken to expectedCartBrand)
    }

    private fun createBrandCartWithoutItemsField(brandToken: Token<BRAND>): BrandCartWithoutItemsField {
        return BrandCartWithoutItemsField(
            brandCart = BrandCart(brandToken = brandToken.id),
        )
    }
}
