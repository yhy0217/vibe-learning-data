package com.faire.layout.top_reordered

import com.faire.badges.top_reordered.TopReorderedCategory
import com.faire.core.localization.FakeEnglishStringTranslator
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.images.ImageTags.CURATED_LOGGED_OUT_CATEGORY_LANDSCAPE_NAV_IMAGE_TAG
import com.faire.layout.top_reordered.GetTopReorderedProductsResponse.Breadcrumb
import com.faire.proto.data.Category
import com.faire.proto.data.Image
import com.faire.proto.data.ServerColor
import com.faire.proto.data.TextStyleType.DISPLAY_M
import com.faire.proto.data.TextStyleType.DISPLAY_S_SERIF
import com.faire.proto.data.TextStyleType.LABEL
import com.faire.proto.data.TextStyleType.PARAGRAPH
import com.faire.proto.layout.shared.ResponsiveRichText
import com.faire.proto.layout.shared.RichTextDecorator.EMPHASIS
import com.faire.proto.slate.foundations.Color
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BADGES)
internal class TopReorderedCategoryHeaderResolverTest {
    private val topReorderedCategoryHeaderResolver = TopReorderedCategoryHeaderResolver(FakeEnglishStringTranslator())

    @Test
    fun `builds the header from the C2 and its C1`() {
        val header = topReorderedCategoryHeaderResolver.resolve(
            category(
                c2Images = listOf(
                    Image(url = "https://cdn.faire.com/bath.jpg", tags = listOf(CURATED_LOGGED_OUT_CATEGORY_LANDSCAPE_NAV_IMAGE_TAG)),
                ),
            ),
        )

        val heroTextColor = ServerColor(slateColor = Color.TEXT_PRIMARY_INVERSE)
        with(header) {
            assertThat(categoryPathIdentifier).isEqualTo("home_living|bath_body")
            assertThat(eyebrowText).isEqualTo(
                TopReorderedRichText.richText("Top Reordered Products", PARAGRAPH, listOf(EMPHASIS), heroTextColor),
            )
            assertThat(title).isEqualTo(TopReorderedRichText.richText("Bath & body", DISPLAY_M, textColor = heroTextColor))
            assertThat(responsiveTitle).isEqualTo(
                ResponsiveRichText(
                    mobileAndAbove = TopReorderedRichText.richText("Bath & body", DISPLAY_S_SERIF, textColor = heroTextColor),
                    desktopAndAbove = TopReorderedRichText.richText("Bath & body", DISPLAY_M, textColor = heroTextColor),
                ),
            )
            assertThat(subtitle).isEqualTo(
                TopReorderedRichText.richText(
                    "Ranked by reorder rate in the past year, updated weekly",
                    PARAGRAPH,
                    textColor = heroTextColor,
                ),
            )
            assertThat(backgroundColor?.slateColor).isIn(
                Color.EXPRESSIVE_SURFACE_OLIVE,
                Color.EXPRESSIVE_SURFACE_EGGPLANT,
                Color.EXPRESSIVE_SURFACE_EARTH,
            )
            assertThat(image).isEqualTo(Image(url = "https://cdn.faire.com/bath.jpg", altText = "Bath & body"))
            assertThat(breadcrumbs).containsExactly(
                Breadcrumb(label = TopReorderedRichText.richText("Home Decor", LABEL), url = "/category/home-decor"),
                Breadcrumb(
                    label = TopReorderedRichText.richText("Bath & body", LABEL),
                    url = "/category/home-decor/subcategory/bath-body",
                ),
            )
        }
    }

    @Test
    fun `leaves the image out when the C2 has no curated landscape image`() {
        val header = topReorderedCategoryHeaderResolver.resolve(category(c2Images = listOf()))

        with(header) {
            assertThat(image).isNull()
            assertThat(backgroundColor).isNotNull()
        }
    }

    private fun category(c2Images: List<Image>): TopReorderedCategory = TopReorderedCategory(
        c1 = Category(name = "Home Decor", pathIdentifier = "home_living", urlId = "home-decor"),
        c2 = Category(
            name = "Bath & body",
            pathIdentifier = "home_living|bath_body",
            urlId = "bath-body",
            images = c2Images,
        ),
        c1UrlId = "home-decor",
        c2UrlId = "bath-body",
        pathIdentifier = "home_living|bath_body",
    )
}
