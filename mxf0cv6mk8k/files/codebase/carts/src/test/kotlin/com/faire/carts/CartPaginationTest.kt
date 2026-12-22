package com.faire.carts

import com.faire.carts.v2.CartPagination
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.CART)
internal class CartPaginationTest {
    @Test
    fun `cart page returns empty when no brand carts`() {
        val result = CartPagination.getCartPage(
            pageNumber = 1L,
            cartItemsPerPage = 10L,
            brandCartInfos = listOf(),
        )

        assertThat(result.pageCount).isEqualTo(0L)
        assertThat(result.brandTokens).isEmpty()

        val result2 = CartPagination.getCartPage(
            pageNumber = 3L,
            cartItemsPerPage = 10L,
            brandCartInfos = listOf(),
        )

        assertThat(result2.pageCount).isEqualTo(0L)
        assertThat(result2.brandTokens).isEmpty()
    }

    @Test
    fun `cart page returns correct brand carts`() {
        val brandCartInfos = listOf(
            buildBrandCartInfo("a", 10L),
            buildBrandCartInfo("b", 2L),
            buildBrandCartInfo("c", 4L),
            buildBrandCartInfo("d", 4L),
            buildBrandCartInfo("e", 5L),
            buildBrandCartInfo("f", 6L),
        )

        with(
            CartPagination.getCartPage(
                pageNumber = 1L,
                cartItemsPerPage = 10L,
                brandCartInfos = brandCartInfos,
            ),
        ) {
            assertThat(pageCount).isEqualTo(4)
            assertThat(brandTokens).containsExactly("a".toToken())
        }

        with(
            CartPagination.getCartPage(
                pageNumber = 2L,
                cartItemsPerPage = 10L,
                brandCartInfos = brandCartInfos,
            ),
        ) {
            assertThat(pageCount).isEqualTo(4)
            assertThat(brandTokens).containsExactly("b".toToken(), "c".toToken(), "d".toToken())
        }

        with(
            CartPagination.getCartPage(
                pageNumber = 3L,
                cartItemsPerPage = 10L,
                brandCartInfos = brandCartInfos,
            ),
        ) {
            assertThat(pageCount).isEqualTo(4)
            assertThat(brandTokens).containsExactly("e".toToken())
        }

        with(
            CartPagination.getCartPage(
                pageNumber = 4L,
                cartItemsPerPage = 10L,
                brandCartInfos = brandCartInfos,
            ),
        ) {
            assertThat(pageCount).isEqualTo(4)
            assertThat(brandTokens).containsExactly("f".toToken())
        }

        assertThat(
            CartPagination.getCartPage(
                brandCartInfos = brandCartInfos,
                pageNumber = 5L,
                cartItemsPerPage = 10L,
            ).brandTokens,
        ).isEmpty()
    }

    @Test
    fun `cart pagination with oversized brand carts returns in separate page`() {
        val brandCartInfos = listOf(
            buildBrandCartInfo("a", 1L),
            buildBrandCartInfo("b", 8L),
            buildBrandCartInfo("c", 3L),
            buildBrandCartInfo("d", 1L),
            buildBrandCartInfo("e", 6L),
            buildBrandCartInfo("f", 15L),
        )

        with(
            CartPagination.getCartPage(
                pageNumber = 1L,
                cartItemsPerPage = 6L,
                brandCartInfos = brandCartInfos,
            ),
        ) {
            assertThat(pageCount).isEqualTo(5)
            assertThat(brandTokens).containsExactly("a".toToken())
        }

        with(
            CartPagination.getCartPage(
                pageNumber = 2L,
                cartItemsPerPage = 6L,
                brandCartInfos = brandCartInfos,
            ),
        ) {
            assertThat(pageCount).isEqualTo(5)
            assertThat(brandTokens).containsExactly("b".toToken())
        }

        with(
            CartPagination.getCartPage(
                pageNumber = 3L,
                cartItemsPerPage = 6L,
                brandCartInfos = brandCartInfos,
            ),
        ) {
            assertThat(pageCount).isEqualTo(5)
            assertThat(brandTokens).containsExactly("c".toToken(), "d".toToken())
        }

        with(
            CartPagination.getCartPage(
                pageNumber = 4L,
                cartItemsPerPage = 6L,
                brandCartInfos = brandCartInfos,
            ),
        ) {
            assertThat(pageCount).isEqualTo(5)
            assertThat(brandTokens).containsExactly("e".toToken())
        }

        with(
            CartPagination.getCartPage(
                pageNumber = 5L,
                cartItemsPerPage = 6L,
                brandCartInfos = brandCartInfos,
            ),
        ) {
            assertThat(pageCount).isEqualTo(5)
            assertThat(brandTokens).containsExactly("f".toToken())
        }
    }

    @Test
    fun `page size 0 returns each brand in individual page`() {
        val brandCartInfos = listOf(
            buildBrandCartInfo("a", 5L),
            buildBrandCartInfo("b", 3L),
            buildBrandCartInfo("c", 4L),
        )

        with(
            CartPagination.getCartPage(
                pageNumber = 1L,
                cartItemsPerPage = 0L,
                brandCartInfos = brandCartInfos,
            ),
        ) {
            assertThat(brandTokens).containsExactly("a".toToken())
            assertThat(pageCount).isEqualTo(3)
        }

        assertThat(
            CartPagination.getCartPage(
                brandCartInfos = brandCartInfos,
                pageNumber = 2L,
                cartItemsPerPage = 0L,
            ).brandTokens,
        ).containsExactly("b".toToken())

        assertThat(
            CartPagination.getCartPage(
                brandCartInfos = brandCartInfos,
                pageNumber = 3L,
                cartItemsPerPage = 0L,
            ).brandTokens,
        ).containsExactly("c".toToken())
    }

    @Test
    fun `large page size returns all brands`() {
        val brandCartInfos = listOf(
            buildBrandCartInfo("a", 15L),
            buildBrandCartInfo("b", 3L),
            buildBrandCartInfo("c", 4L),
            buildBrandCartInfo("d", 13),
        )

        with(
            CartPagination.getCartPage(
                pageNumber = 1L,
                cartItemsPerPage = 1000L,
                brandCartInfos = brandCartInfos,
            ),
        ) {
            assertThat(brandTokens).containsExactly("a".toToken(), "b".toToken(), "c".toToken(), "d".toToken())
            assertThat(pageCount).isEqualTo(1)
        }
    }

    private fun buildBrandCartInfo(
        brandToken: String,
        itemCount: Long,
    ): CartPagination.BrandCartInfo {
        return CartPagination.BrandCartInfo(
            brandToken = brandToken.toToken(),
            itemCount = itemCount,
        )
    }
}
