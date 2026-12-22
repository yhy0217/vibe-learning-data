package com.faire.layout.stores_like_yours

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.badges.LayoutPreviouslyOrderedProductsFetcher
import com.faire.proto.layout.LayoutRetailer
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val CAROUSEL_LIMIT = StoresLikeYoursHubProductCarouselBuilder.MAX_CANDIDATE_PRODUCTS

@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
internal class StoresLikeYoursBannerProductsFetcherTest {
    private val retailerToken = Token.generate<RETAILER>()
    private val retailer = LayoutRetailer(token = retailerToken.id)

    private val matched = tokens(4)
    private val topReordered = tokens(4)
    private val popularNearYou = tokens(4)

    private val matchedProductsFetcher = mockk<StoresLikeYoursProductsFetcher>()
    private val topReorderedProductsFetcher = mockk<DynamoTopReorderedProductsFetcher>()
    private val popularNearYouFetcher = mockk<DynamoPopularNearYouFetcher>()
    private val previouslyOrderedProductsFetcher = mockk<LayoutPreviouslyOrderedProductsFetcher> {
        every { getPreviouslyOrderedProductTokens(retailerToken, any()) } returns setOf()
    }
    private val fetcher = StoresLikeYoursBannerProductsFetcher(
        matchedProductsFetcher = matchedProductsFetcher,
        topReorderedProductsFetcher = topReorderedProductsFetcher,
        popularNearYouFetcher = popularNearYouFetcher,
        productSelector = StoresLikeYoursProductSelector(previouslyOrderedProductsFetcher),
    )

    @Test
    fun `merges the products of the three carousels one carousel after the other`() {
        givenMatched(matched)
        givenTopReordered(topReordered)
        givenPopularNearYou(popularNearYou)

        assertThat(fetcher.products(retailerToken, retailer)).isEqualTo(
            StoresLikeYoursModuleResult.Available(
                listOf(
                    matched[0],
                    topReordered[0],
                    popularNearYou[0],
                    matched[1],
                    topReordered[1],
                    popularNearYou[1],
                    matched[2],
                    topReordered[2],
                    popularNearYou[2],
                    matched[3],
                    topReordered[3],
                    popularNearYou[3],
                ),
            ),
        )
    }

    @Test
    fun `keeps a product that several carousels share once, in its first place`() {
        givenMatched(listOf(matched[0], matched[1], matched[2]))
        givenTopReordered(listOf(matched[1], topReordered[0], topReordered[1]))
        givenPopularNearYou(listOf(matched[2], matched[0], popularNearYou[0]))

        assertThat(fetcher.products(retailerToken, retailer)).isEqualTo(
            StoresLikeYoursModuleResult.Available(
                listOf(matched[0], matched[1], matched[2], topReordered[0], topReordered[1], popularNearYou[0]),
            ),
        )
    }

    @Test
    fun `leaves out the products the retailer already ordered`() {
        givenMatched(listOf(matched[0], matched[1]))
        givenTopReordered(topReordered.take(3) + matched[1])
        givenPopularNearYou(popularNearYou)
        every { previouslyOrderedProductsFetcher.getPreviouslyOrderedProductTokens(retailerToken, any()) } returns
            setOf(matched[0], topReordered[0])

        val products = (fetcher.products(retailerToken, retailer) as StoresLikeYoursModuleResult.Available).data

        assertThat(products).doesNotContain(matched[0], topReordered[0])
        assertThat(products).containsExactlyInAnyOrderElementsOf(
            listOf(matched[1]) + topReordered.subList(1, 3) + popularNearYou,
        )
    }

    @Test
    fun `keeps at most as many candidates as one Hub carousel`() {
        val manyTopReordered = tokens(40)
        every { matchedProductsFetcher.products(retailerToken, CAROUSEL_LIMIT) } returns StoresLikeYoursModuleResult.Hidden
        givenTopReordered(manyTopReordered)
        every { popularNearYouFetcher.popularNearYou(retailer, CAROUSEL_LIMIT) } returns StoresLikeYoursModuleResult.Hidden

        assertThat(fetcher.products(retailerToken, retailer)).isEqualTo(
            StoresLikeYoursModuleResult.Available(manyTopReordered.take(36)),
        )
    }

    @Test
    fun `draws a third of the candidates from each full carousel`() {
        val fullMatched = tokens(12)
        val fullTopReordered = tokens(36)
        val fullPopularNearYou = tokens(36)
        givenMatched(fullMatched)
        givenTopReordered(fullTopReordered)
        givenPopularNearYou(fullPopularNearYou)

        val products = (fetcher.products(retailerToken, retailer) as StoresLikeYoursModuleResult.Available).data

        assertThat(products).hasSize(36)
        assertThat(products.take(12)).containsExactlyInAnyOrderElementsOf(
            fullMatched.take(4) + fullTopReordered.take(4) + fullPopularNearYou.take(4),
        )
    }

    @Test
    fun `serves the matched products alone when the other carousels have none`() {
        val sixMatched = tokens(6)
        givenMatched(sixMatched)
        every { topReorderedProductsFetcher.topReorderedProducts(retailerToken, CAROUSEL_LIMIT) } returns
            StoresLikeYoursModuleResult.Hidden
        every { popularNearYouFetcher.popularNearYou(retailer, CAROUSEL_LIMIT) } returns StoresLikeYoursModuleResult.Hidden

        assertThat(fetcher.products(retailerToken, retailer)).isEqualTo(
            StoresLikeYoursModuleResult.Available(sixMatched),
        )
    }

    @Test
    fun `serves the Dynamo carousels when the retailer has no matched products`() {
        every { matchedProductsFetcher.products(retailerToken, CAROUSEL_LIMIT) } returns StoresLikeYoursModuleResult.Hidden
        givenTopReordered(topReordered)
        givenPopularNearYou(popularNearYou)

        assertThat(fetcher.products(retailerToken, retailer)).isEqualTo(
            StoresLikeYoursModuleResult.Available(
                listOf(
                    topReordered[0],
                    popularNearYou[0],
                    topReordered[1],
                    popularNearYou[1],
                    topReordered[2],
                    popularNearYou[2],
                    topReordered[3],
                    popularNearYou[3],
                ),
            ),
        )
    }

    @Test
    fun `skips popular near you without reading it when there is no retailer`() {
        givenMatched(matched)
        givenTopReordered(topReordered)

        assertThat(fetcher.products(retailerToken, retailer = null)).isEqualTo(
            StoresLikeYoursModuleResult.Available(
                listOf(
                    matched[0],
                    topReordered[0],
                    matched[1],
                    topReordered[1],
                    matched[2],
                    topReordered[2],
                    matched[3],
                    topReordered[3],
                ),
            ),
        )
        verify(exactly = 0) { popularNearYouFetcher.popularNearYou(any(), any()) }
    }

    @Test
    fun `is hidden when fewer than 6 distinct products remain`() {
        givenMatched(matched)
        givenTopReordered(listOf(matched[0], matched[1], topReordered[0]))
        every { popularNearYouFetcher.popularNearYou(retailer, CAROUSEL_LIMIT) } returns StoresLikeYoursModuleResult.Hidden

        assertThat(fetcher.products(retailerToken, retailer)).isEqualTo(StoresLikeYoursModuleResult.Hidden)
    }

    @Test
    fun `is hidden when no carousel has products`() {
        every { matchedProductsFetcher.products(retailerToken, CAROUSEL_LIMIT) } returns StoresLikeYoursModuleResult.Hidden
        every { topReorderedProductsFetcher.topReorderedProducts(retailerToken, CAROUSEL_LIMIT) } returns
            StoresLikeYoursModuleResult.Hidden
        every { popularNearYouFetcher.popularNearYou(retailer, CAROUSEL_LIMIT) } returns StoresLikeYoursModuleResult.Hidden

        assertThat(fetcher.products(retailerToken, retailer)).isEqualTo(StoresLikeYoursModuleResult.Hidden)
    }

    private fun givenMatched(products: List<Token<PRODUCT>>) {
        every { matchedProductsFetcher.products(retailerToken, CAROUSEL_LIMIT) } returns
            StoresLikeYoursModuleResult.Available(products)
    }

    private fun givenTopReordered(products: List<Token<PRODUCT>>) {
        every { topReorderedProductsFetcher.topReorderedProducts(retailerToken, CAROUSEL_LIMIT) } returns
            StoresLikeYoursModuleResult.Available(StoresLikeYoursStoreTypeProducts("gift_shop", products))
    }

    private fun givenPopularNearYou(products: List<Token<PRODUCT>>) {
        every { popularNearYouFetcher.popularNearYou(retailer, CAROUSEL_LIMIT) } returns
            StoresLikeYoursModuleResult.Available(StoresLikeYoursStoreTypeProducts("gift_shop", products))
    }

    private fun tokens(count: Int): List<Token<PRODUCT>> = List(count) { Token.generate<PRODUCT>() }
}
