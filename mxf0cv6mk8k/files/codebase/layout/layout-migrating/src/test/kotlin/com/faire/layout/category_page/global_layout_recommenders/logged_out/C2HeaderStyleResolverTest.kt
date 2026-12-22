package com.faire.layout.category_page.global_layout_recommenders.logged_out

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.images.ImageTags.CURATED_LOGGED_OUT_CATEGORY_LANDSCAPE_NAV_IMAGE_TAG
import com.faire.layout.category_page.global_layout_recommenders.logged_out.C2HeaderStyleResolver.backgroundColor
import com.faire.layout.category_page.global_layout_recommenders.logged_out.C2HeaderStyleResolver.backgroundHexColor
import com.faire.layout.category_page.global_layout_recommenders.logged_out.C2HeaderStyleResolver.bannerImage
import com.faire.proto.data.Category
import com.faire.proto.data.Image
import com.faire.proto.slate.foundations.Color
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.LOGGED_OUT_RETAILERS)
internal class C2HeaderStyleResolverTest {
    @Test
    fun `background color is stable for a category and drawn from the C2 palette`() {
        val color = backgroundColor("home_living|bath_body")

        assertThat(backgroundColor("home_living|bath_body")).isEqualTo(color)
        assertThat(color).isIn(
            Color.EXPRESSIVE_SURFACE_OLIVE,
            Color.EXPRESSIVE_SURFACE_EGGPLANT,
            Color.EXPRESSIVE_SURFACE_EARTH,
        )
    }

    @Test
    fun `hex background color matches the slate color for every category`() {
        val hexBySlateColor = mapOf(
            Color.EXPRESSIVE_SURFACE_OLIVE to "#595604",
            Color.EXPRESSIVE_SURFACE_EGGPLANT to "#41252A",
            Color.EXPRESSIVE_SURFACE_EARTH to "#453200",
        )

        for (pathIdentifier in listOf("home_living|bath_body", "pets|cats", "women|apparel_2", "food_drink|snacks")) {
            assertThat(backgroundHexColor(pathIdentifier).hexcode)
                .isEqualTo(hexBySlateColor.getValue(backgroundColor(pathIdentifier)))
        }
    }

    @Test
    fun `text color matches the contrast of the category background surface`() {
        for (pathIdentifier in listOf("home_living|bath_body", "pets|cats", "women|apparel_2", "food_drink|snacks")) {
            assertThat(C2HeaderStyleResolver.textColor(pathIdentifier))
                .isEqualTo(Color.TEXT_PRIMARY_INVERSE)
        }
    }

    @Test
    fun `banner image is the curated landscape image with the category name as alt text`() {
        val category = Category(
            name = "Bath & body",
            images = listOf(
                Image(url = "https://cdn.faire.com/other.jpg", tags = listOf("other")),
                Image(url = "https://cdn.faire.com/banner.jpg", tags = listOf(CURATED_LOGGED_OUT_CATEGORY_LANDSCAPE_NAV_IMAGE_TAG)),
            ),
        )

        assertThat(bannerImage(category))
            .isEqualTo(Image(url = "https://cdn.faire.com/banner.jpg", altText = "Bath & body"))
    }

    @Test
    fun `banner image is absent when the category has no curated landscape image`() {
        val category = Category(
            name = "Apparel",
            images = listOf(Image(url = "https://cdn.faire.com/other.jpg", tags = listOf("other"))),
        )

        assertThat(bannerImage(category)).isNull()
    }
}
