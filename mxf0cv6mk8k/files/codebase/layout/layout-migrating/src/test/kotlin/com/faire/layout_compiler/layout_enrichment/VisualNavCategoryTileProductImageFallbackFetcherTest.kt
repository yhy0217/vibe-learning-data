package com.faire.layout_compiler.layout_enrichment

import com.faire.category.CategoryTree
import com.faire.common.RetailerToken
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.core.cache.FakeRedisOnlyCacheProvider
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.LayoutEntitiesProvider
import com.faire.proto.data.Image
import com.faire.proto.data.LayoutProduct
import com.faire.search.ProductsCatNavClient
import com.faire.search.client.utils.ResponsePaginationData
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BROWSE_INFRASTRUCTURE)
internal class VisualNavCategoryTileProductImageFallbackFetcherTest {
    private val catNavClient: ProductsCatNavClient = mockk()
    private val layoutEntitiesProvider: LayoutEntitiesProvider = mockk()
    private val retailerTokenProvider: ActionScopedOptional<RetailerToken> = mockk()
    private val navigationTree: CategoryTree = mockk()

    private lateinit var fetcher: VisualNavCategoryTileProductImageFallbackFetcher

    @BeforeEach
    fun setUp() {
        every { retailerTokenProvider.getIfInScope() } returns null
        every { navigationTree.hasPathIdentifier(any()) } returns true
        fetcher = VisualNavCategoryTileProductImageFallbackFetcher(
            redisOnlyCacheProvider = FakeRedisOnlyCacheProvider(),
            catNavClient = catNavClient,
            layoutEntitiesProvider = layoutEntitiesProvider,
            retailerTokenProvider = retailerTokenProvider,
        )
    }

    @Test
    fun `returns distinct front and back images deduped by brand`() {
        val sameBrandToken = "brand_1"
        val otherBrandToken = "brand_2"
        val productA = "p_1".toToken<PRODUCT>()
        val productB = "p_2".toToken<PRODUCT>()
        val productC = "p_3".toToken<PRODUCT>()
        val imageA = Image(url = "https://cdn.faire.com/a.jpg")
        val imageC = Image(url = "https://cdn.faire.com/c.jpg")
        givenSearchResults("home_living", listOf(productA, productB, productC))
        every { layoutEntitiesProvider.getLayoutProductsByToken(listOf(productA, productB, productC)) } returns mapOf(
            productA to layoutProduct(brandToken = sameBrandToken, image = imageA),
            productB to layoutProduct(brandToken = sameBrandToken, image = Image(url = "https://cdn.faire.com/b.jpg")),
            productC to layoutProduct(brandToken = otherBrandToken, image = imageC),
        )

        assertThat(fetcher.getFallbackFrontImage("home_living", navigationTree)).isEqualTo(imageA)
        assertThat(fetcher.getFallbackBackImage("home_living", navigationTree)).isEqualTo(imageC)
    }

    @Test
    fun `returns null for both images when search returns no products`() {
        givenSearchResults("home_living", listOf())
        every { layoutEntitiesProvider.getLayoutProductsByToken(listOf()) } returns mapOf()

        assertThat(fetcher.getFallbackFrontImage("home_living", navigationTree)).isNull()
        assertThat(fetcher.getFallbackBackImage("home_living", navigationTree)).isNull()
    }

    @Test
    fun `returns null without searching when the category is not in the user's tree`() {
        val productToken = "p_1".toToken<PRODUCT>()
        givenSearchResults("home_living", listOf(productToken))
        every { layoutEntitiesProvider.getLayoutProductsByToken(listOf(productToken)) } returns mapOf(
            productToken to layoutProduct(brandToken = "brand_1", image = Image(url = "https://cdn.faire.com/a.jpg")),
        )
        every { navigationTree.hasPathIdentifier("home_living") } returns false

        assertThat(fetcher.getFallbackFrontImage("home_living", navigationTree)).isNull()
        assertThat(fetcher.getFallbackBackImage("home_living", navigationTree)).isNull()
    }

    @Test
    fun `returns null instead of throwing when search fails`() {
        every { catNavClient.search(categoryPathIdentifier = "home_living", paginationData = any()) } throws
            RuntimeException("search unavailable")

        assertThat(fetcher.getFallbackFrontImage("home_living", navigationTree)).isNull()
        assertThat(fetcher.getFallbackBackImage("home_living", navigationTree)).isNull()
    }

    @Test
    fun `does not cache a failed search, so a later lookup retries`() {
        val productToken = "p_1".toToken<PRODUCT>()
        val image = Image(url = "https://cdn.faire.com/a.jpg")
        val response = ProductsCatNavClient.ProductsCatNavResponse(
            productTokens = listOf(productToken),
            paginationData = ResponsePaginationData(pageNumber = 1, pageSize = 5, pageCount = 1, totalResults = 0),
            promotedTypesByIndex = mapOf(),
            retrievalAndRankingDebugInfo = null,
            impressionIdByIndex = mapOf(),
            requestId = null,
            cachedRequestId = null,
            settingsToAssignOnGridView = setOf(),
        )
        var callCount = 0
        // The first call fails; if that failure were wrongly cached, the second call would return the
        // cached empty result instead of retrying search and returning the real image below.
        every {
            catNavClient.search(categoryPathIdentifier = "home_living", paginationData = any())
        } answers {
            callCount++
            if (callCount == 1) throw RuntimeException("search unavailable") else response
        }
        every { layoutEntitiesProvider.getLayoutProductsByToken(listOf(productToken)) } returns mapOf(
            productToken to layoutProduct(brandToken = "brand_1", image = image),
        )

        assertThat(fetcher.getFallbackFrontImage("home_living", navigationTree)).isNull()
        assertThat(fetcher.getFallbackFrontImage("home_living", navigationTree)).isEqualTo(image)
    }

    @Test
    fun `caches results so a repeat lookup does not search again`() {
        val productToken = "p_1".toToken<PRODUCT>()
        val image = Image(url = "https://cdn.faire.com/a.jpg")
        // Stubbed to succeed only once; if the second lookup wrongly searched again instead of using the
        // cache, it would hit this failure and return null instead of the expected image.
        every {
            catNavClient.search(categoryPathIdentifier = "home_living", paginationData = any())
        } returns ProductsCatNavClient.ProductsCatNavResponse(
            productTokens = listOf(productToken),
            paginationData = ResponsePaginationData(pageNumber = 1, pageSize = 5, pageCount = 1, totalResults = 0),
            promotedTypesByIndex = mapOf(),
            retrievalAndRankingDebugInfo = null,
            impressionIdByIndex = mapOf(),
            requestId = null,
            cachedRequestId = null,
            settingsToAssignOnGridView = setOf(),
        ) andThenThrows RuntimeException("should not be called again")
        every { layoutEntitiesProvider.getLayoutProductsByToken(listOf(productToken)) } returns mapOf(
            productToken to layoutProduct(brandToken = "brand_1", image = image),
        )

        assertThat(fetcher.getFallbackFrontImage("home_living", navigationTree)).isEqualTo(image)
        assertThat(fetcher.getFallbackFrontImage("home_living", navigationTree)).isEqualTo(image)
    }

    @Test
    fun `passes the in-scope retailer token to search, without it affecting the cache key`() {
        val retailerToken = Token.generate<RETAILER>()
        every { retailerTokenProvider.getIfInScope() } returns RetailerToken(retailerToken)
        val productToken = "p_1".toToken<PRODUCT>()
        val image = Image(url = "https://cdn.faire.com/a.jpg")
        every {
            catNavClient.search(
                categoryPathIdentifier = "home_living",
                retailerToken = retailerToken,
                paginationData = any(),
            )
        } returns ProductsCatNavClient.ProductsCatNavResponse(
            productTokens = listOf(productToken),
            paginationData = ResponsePaginationData(pageNumber = 1, pageSize = 5, pageCount = 1, totalResults = 0),
            promotedTypesByIndex = mapOf(),
            retrievalAndRankingDebugInfo = null,
            impressionIdByIndex = mapOf(),
            requestId = null,
            cachedRequestId = null,
            settingsToAssignOnGridView = setOf(),
        )
        every { layoutEntitiesProvider.getLayoutProductsByToken(listOf(productToken)) } returns mapOf(
            productToken to layoutProduct(brandToken = "brand_1", image = image),
        )

        assertThat(fetcher.getFallbackFrontImage("home_living", navigationTree)).isEqualTo(image)
    }

    private fun givenSearchResults(categoryPathIdentifier: String, productTokens: List<Token<PRODUCT>>) {
        every {
            catNavClient.search(categoryPathIdentifier = categoryPathIdentifier, paginationData = any())
        } returns ProductsCatNavClient.ProductsCatNavResponse(
            productTokens = productTokens,
            paginationData = ResponsePaginationData(pageNumber = 1, pageSize = 5, pageCount = 1, totalResults = 0),
            promotedTypesByIndex = mapOf(),
            retrievalAndRankingDebugInfo = null,
            impressionIdByIndex = mapOf(),
            requestId = null,
            cachedRequestId = null,
            settingsToAssignOnGridView = setOf(),
        )
    }

    private fun layoutProduct(brandToken: String, image: Image): LayoutProduct {
        return LayoutProduct(brandToken = brandToken, images = listOf(image))
    }
}
