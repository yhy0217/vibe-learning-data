package com.faire.layout_compiler.product_tiles.producers

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.ProductForEnrichment
import com.faire.layout.product.ProductTileVideoFetcher
import com.faire.proto.data.MediaAssetOverride
import com.faire.proto.data.MediaAssetOverride.MediaAssetFormat.AUTOPLAY_VIDEO
import com.faire.proto.data.MediaAssetOverride.MediaAssetFormat.STATIC_IMAGE
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.entry
import org.junit.jupiter.api.Test

private const val VIDEO_URL = "https://cdn.faire.com/v_test.m3u8"
private val VIDEO_PRODUCT_TOKEN = Token.generate<PRODUCT>()
private val STATIC_PRODUCT_TOKEN = Token.generate<PRODUCT>()

@TagProductArea(ProductArea.PRODUCT_TILE)
internal class LayoutProductTileVideoProducerTest {
    private val fetchedTokenSets = mutableListOf<Set<Token<PRODUCT>>>()

    private val productTileVideoFetcher = mockk<ProductTileVideoFetcher>()
    private val producer = LayoutProductTileVideoProducer(
        productTileVideoFetcher = productTileVideoFetcher,
    )

    @Test
    fun `resolves videos only for products marked as autoplay video`() {
        stubFetcher(mapOf(VIDEO_PRODUCT_TOKEN to VIDEO_URL))

        val tileVideoUrls = producer.produces(
            listOf(
                product(VIDEO_PRODUCT_TOKEN, AUTOPLAY_VIDEO),
                product(STATIC_PRODUCT_TOKEN, STATIC_IMAGE),
            ),
        )

        assertThat(tileVideoUrls.byProductToken).containsExactly(entry(VIDEO_PRODUCT_TOKEN, VIDEO_URL))
        assertThat(fetchedTokenSets).containsExactly(setOf(VIDEO_PRODUCT_TOKEN))
    }

    @Test
    fun `does not read the replica when no product is marked`() {
        stubFetcher(mapOf())

        val tileVideoUrls = producer.produces(
            listOf(
                product(VIDEO_PRODUCT_TOKEN, format = null),
                product(STATIC_PRODUCT_TOKEN, STATIC_IMAGE),
            ),
        )

        assertThat(tileVideoUrls.byProductToken).isEmpty()
        assertThat(fetchedTokenSets).isEmpty()
    }

    @Test
    fun `falls back to a static tile when a marked product has no video`() {
        stubFetcher(mapOf())

        val tileVideoUrls = producer.produces(listOf(product(VIDEO_PRODUCT_TOKEN, AUTOPLAY_VIDEO)))

        assertThat(tileVideoUrls.byProductToken).isEmpty()
        assertThat(fetchedTokenSets).containsExactly(setOf(VIDEO_PRODUCT_TOKEN))
    }

    @Test
    fun `resolves the videos that exist when only some marked products have one`() {
        stubFetcher(mapOf(VIDEO_PRODUCT_TOKEN to VIDEO_URL))

        val tileVideoUrls = producer.produces(
            listOf(
                product(VIDEO_PRODUCT_TOKEN, AUTOPLAY_VIDEO),
                product(STATIC_PRODUCT_TOKEN, AUTOPLAY_VIDEO),
            ),
        )

        assertThat(tileVideoUrls.byProductToken).containsExactly(entry(VIDEO_PRODUCT_TOKEN, VIDEO_URL))
    }

    private fun stubFetcher(urlsByProductToken: Map<Token<PRODUCT>, String>) {
        every { productTileVideoFetcher.getTileVideoUrls(any()) } answers {
            fetchedTokenSets += firstArg<Set<Token<PRODUCT>>>()
            urlsByProductToken
        }
    }

    private fun product(
        token: Token<PRODUCT>,
        format: MediaAssetOverride.MediaAssetFormat?,
    ): ProductForEnrichment {
        return ProductForEnrichment(
            token = token,
            promotedBy = listOf(),
            isPromoted = true,
            impressionId = null,
            mediaAssetOverride = format?.let { MediaAssetOverride(format = it) },
        )
    }
}
