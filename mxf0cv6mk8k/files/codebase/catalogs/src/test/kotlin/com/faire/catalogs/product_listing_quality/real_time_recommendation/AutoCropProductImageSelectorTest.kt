package com.faire.catalogs.product_listing_quality.real_time_recommendation

import com.faire.catalogs.product_listing_quality.service.real_time_recommendation.images.AutoCropProductImageSelector
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.Image
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
internal class AutoCropProductImageSelectorTest {
    @Test
    fun `selectSourceImage selects hero from product images`() {
        val productImage = image(type = Image.Type.PRODUCT, url = "product", sequence = 1L)
        val heroImage = image(type = Image.Type.HERO, url = "hero", sequence = 2L)

        assertThat(AutoCropProductImageSelector.selectSourceImage(listOf(productImage, heroImage))?.url)
            .isEqualTo("hero")
    }

    @Test
    fun `selectSourceImage returns null when no product images are available`() {
        assertThat(AutoCropProductImageSelector.selectSourceImage(listOf())).isNull()
    }

    private fun image(type: Image.Type, url: String, sequence: Long): Image {
        return Image(
            type = type,
            url = url,
            sequence = sequence,
        )
    }
}
