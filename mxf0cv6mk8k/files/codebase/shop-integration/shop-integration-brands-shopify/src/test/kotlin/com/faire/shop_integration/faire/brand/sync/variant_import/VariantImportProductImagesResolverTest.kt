package com.faire.shop_integration.faire.brand.sync.variant_import

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.Image
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val EXISTING_IMAGE_TOKEN = "i_existing"
private const val EXISTING_IMAGE_URL = "https://example.com/existing.jpg"
private const val NEW_IMAGE_URL = "https://example.com/new.jpg"
private const val SECOND_NEW_IMAGE_URL = "https://example.com/second-new.jpg"

@TagProductArea(ProductArea.BRAND_SHOPIFY_VARIANT_IMPORT)
internal class VariantImportProductImagesResolverTest {
    private val existingImage = Image(token = EXISTING_IMAGE_TOKEN, url = EXISTING_IMAGE_URL, sequence = 1)

    @Test
    fun `when images are promoted, they follow the current images in order`() {
        val requestImages = VariantImportProductImagesResolver.imagesForRequest(
            currentImages = listOf(existingImage),
            imagesToPromote = listOf(Image(url = NEW_IMAGE_URL), Image(url = SECOND_NEW_IMAGE_URL)),
        )

        assertThat(requestImages.map { it.url to it.sequence })
            .containsExactly(EXISTING_IMAGE_URL to 1L, NEW_IMAGE_URL to 2L, SECOND_NEW_IMAGE_URL to 3L)
    }

    @Test
    fun `when nothing is promoted, the request carries the current images`() {
        val requestImages = VariantImportProductImagesResolver.imagesForRequest(
            currentImages = listOf(existingImage),
            imagesToPromote = listOf(),
        )

        assertThat(requestImages).containsExactly(existingImage)
    }
}
