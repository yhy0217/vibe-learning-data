package com.faire.search

import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT_BASED_COLLECTION
import com.faire.common.UrlFactory
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.search.BrandSearchDestinationResolver.resolveBrandSearchDestination
import io.mockk.every
import io.mockk.mockk
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

@TagProductArea(ProductArea.SEARCH)
internal class BrandSearchDestinationResolverTest {
    private val mockUrlFactory = mockk<UrlFactory>()

    private val distributorBrandToken = "b_849n5pbfjm".toToken<BRAND>()
    private val collectionUrl = "https://www.faire.com/product-based-collection/pbc_eksh2r4jhe".toHttpUrl()
    private val brandPageUrl = "https://www.faire.com/brand/b_849n5pbfjm?refS=zenana".toHttpUrl()

    @Test
    fun `sends the hardcoded distributor brand to its collection when enabled`() {
        every {
            mockUrlFactory.productBasedCollectionPage("pbc_eksh2r4jhe".toToken<PRODUCT_BASED_COLLECTION>())
        } returns collectionUrl

        val destination = resolveBrandSearchDestination(
            brandToken = distributorBrandToken,
            query = "zenana",
            urlFactory = mockUrlFactory,
            isCollectionLinkEnabled = { true },
        )

        assertThat(destination).isEqualTo(collectionUrl)
    }

    @Test
    fun `sends the hardcoded distributor brand to its brand page when disabled`() {
        every { mockUrlFactory.brandSearch(distributorBrandToken, "zenana") } returns brandPageUrl

        val destination = resolveBrandSearchDestination(
            brandToken = distributorBrandToken,
            query = "zenana",
            urlFactory = mockUrlFactory,
            isCollectionLinkEnabled = { false },
        )

        assertThat(destination).isEqualTo(brandPageUrl)
    }

    @Test
    fun `sends every other brand to its brand page without reading the setting`() {
        val otherBrandToken = "b_notthedistributor".toToken<BRAND>()
        val otherBrandPageUrl = "https://www.faire.com/brand/b_notthedistributor?refS=zenana".toHttpUrl()
        every { mockUrlFactory.brandSearch(otherBrandToken, "zenana") } returns otherBrandPageUrl

        val destination = resolveBrandSearchDestination(
            brandToken = otherBrandToken,
            query = "zenana",
            urlFactory = mockUrlFactory,
            isCollectionLinkEnabled = { error("setting should not be read for other brands") },
        )

        assertThat(destination).isEqualTo(otherBrandPageUrl)
    }

    @ParameterizedTest
    @ValueSource(strings = ["zenana", "Zenana", "ZENANA", "  zenana  "])
    fun `sends the hardcoded distributor brand to its collection for the exact query ignoring case and whitespace`(
        query: String,
    ) {
        every {
            mockUrlFactory.productBasedCollectionPage("pbc_eksh2r4jhe".toToken<PRODUCT_BASED_COLLECTION>())
        } returns collectionUrl

        val destination = resolveBrandSearchDestination(
            brandToken = distributorBrandToken,
            query = query,
            urlFactory = mockUrlFactory,
            isCollectionLinkEnabled = { true },
        )

        assertThat(destination).isEqualTo(collectionUrl)
    }

    @ParameterizedTest
    @ValueSource(strings = ["zenana tops", "zenana dress", "42pops", "zenanas", "not zenana", ""])
    fun `sends the hardcoded distributor brand to its brand page for any other query without reading the setting`(
        query: String,
    ) {
        val queryBrandPageUrl = "https://www.faire.com/brand/b_849n5pbfjm?refS=other".toHttpUrl()
        every { mockUrlFactory.brandSearch(distributorBrandToken, query) } returns queryBrandPageUrl

        val destination = resolveBrandSearchDestination(
            brandToken = distributorBrandToken,
            query = query,
            urlFactory = mockUrlFactory,
            isCollectionLinkEnabled = { error("setting should not be read for other queries") },
        )

        assertThat(destination).isEqualTo(queryBrandPageUrl)
    }
}
