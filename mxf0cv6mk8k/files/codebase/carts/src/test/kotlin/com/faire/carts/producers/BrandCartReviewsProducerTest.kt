package com.faire.carts.producers

import com.faire.carts.PaginatedBrandCartsDataFixture
import com.faire.carts.v2.BrandCartReviewLoader
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_CART
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.carts.BrandCartV2
import com.faire.test.asserts.containsExactly
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.CART_COLLABORATION)
internal class BrandCartReviewsProducerTest {
    private val brandCartReviewLoaderStub = mockk<BrandCartReviewLoader>()
    private val producer = BrandCartReviewsProducer(brandCartReviewLoaderStub)

    @Test
    fun `producer returns empty map when no brand carts exist`() {
        every { brandCartReviewLoaderStub.loadMostRecentBrandCartReviews(listOf()) } returns mapOf()

        assertThat(producer.produces(PaginatedBrandCartsDataFixture.create(listOf()))).isEmpty()
    }

    @Test
    fun `producer returns single review when one brand cart exists`() {
        val brandToken = Token.generate<BRAND>()
        val paginatedBrandCartData = PaginatedBrandCartsDataFixture.create(listOf(brandToken))
        val brandCartToken = paginatedBrandCartData.brandCarts.single().brandCart!!.token!!.toToken<BRAND_CART>()
        val expectedReview = BrandCartV2.BrandCartReview(
            status = BrandCartV2.ReviewStatus.NEEDS_REVIEW,
            requestedBy = "Test User",
        )

        every {
            brandCartReviewLoaderStub.loadMostRecentBrandCartReviews(listOf(brandCartToken))
        } returns mapOf(brandCartToken to expectedReview)

        assertThat(producer.produces(paginatedBrandCartData)).containsExactly(brandCartToken to expectedReview)
    }

    @Test
    fun `producer returns multiple reviews when multiple brand carts exist`() {
        val brandToken1 = Token.generate<BRAND>()
        val brandToken2 = Token.generate<BRAND>()
        val paginatedBrandCartData = PaginatedBrandCartsDataFixture.create(listOf(brandToken1, brandToken2))
        val brandCartToken1 = paginatedBrandCartData.brandCarts.single { it.brandCart!!.brandToken == brandToken1.id }
            .brandCart!!.token!!.toToken<BRAND_CART>()
        val brandCartToken2 = paginatedBrandCartData.brandCarts.single { it.brandCart!!.brandToken == brandToken2.id }
            .brandCart!!.token!!.toToken<BRAND_CART>()
        val expectedReview1 = BrandCartV2.BrandCartReview(
            status = BrandCartV2.ReviewStatus.NEEDS_REVIEW,
            requestedBy = "User One",
        )
        val expectedReview2 = BrandCartV2.BrandCartReview(
            status = BrandCartV2.ReviewStatus.NEEDS_REVIEW,
            requestedBy = "User Two",
        )

        every {
            brandCartReviewLoaderStub.loadMostRecentBrandCartReviews(listOf(brandCartToken1, brandCartToken2))
        } returns mapOf(
            brandCartToken1 to expectedReview1,
            brandCartToken2 to expectedReview2,
        )

        val result = producer.produces(paginatedBrandCartData)

        assertThat(result).containsExactly(
            brandCartToken1 to expectedReview1,
            brandCartToken2 to expectedReview2,
        )
    }

    @Test
    fun `producer handles partial results from loader`() {
        val brandToken1 = Token.generate<BRAND>()
        val brandToken2 = Token.generate<BRAND>()
        val paginatedBrandCartData = PaginatedBrandCartsDataFixture.create(listOf(brandToken1, brandToken2))
        val brandCartToken1 = paginatedBrandCartData.brandCarts.single { it.brandCart!!.brandToken == brandToken1.id }
            .brandCart!!.token!!.toToken<BRAND_CART>()
        val brandCartToken2 = paginatedBrandCartData.brandCarts.single { it.brandCart!!.brandToken == brandToken2.id }
            .brandCart!!.token!!.toToken<BRAND_CART>()
        val expectedReview1 = BrandCartV2.BrandCartReview(
            status = BrandCartV2.ReviewStatus.NEEDS_REVIEW,
            requestedBy = "User One",
        )

        every {
            brandCartReviewLoaderStub.loadMostRecentBrandCartReviews(listOf(brandCartToken1, brandCartToken2))
        } returns mapOf(brandCartToken1 to expectedReview1)

        assertThat(producer.produces(paginatedBrandCartData)).containsExactly(brandCartToken1 to expectedReview1)
    }
}
