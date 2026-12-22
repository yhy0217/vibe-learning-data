package com.faire.layout.content_modules.providers

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.images.ImageTags.CATEGORY_IMAGE_TAG
import com.faire.images.ImageTags.CURATED_LOGGED_OUT_CATEGORY_LANDSCAPE_NAV_IMAGE_TAG
import com.faire.images.ImageTags.LOGGED_OUT_SQUARE_CATEGORY_IMAGE_TAG
import com.faire.images.ImageTags.PORTRAIT_CATEGORY_IMAGE_TAG
import com.faire.images.ImageTags.SQUARE_CATEGORY_IMAGE_TAG
import com.faire.proto.data.Image
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SEO)
internal class AeoArticleImageResolverTest {

    @Test
    fun `returns null when there are no images`() {
        assertThat(AeoArticleImageResolver.resolveImage(listOf())).isNull()
    }

    @Test
    fun `prefers the curated landscape nav image over all other tags`() {
        val curated = image("img_curated", CURATED_LOGGED_OUT_CATEGORY_LANDSCAPE_NAV_IMAGE_TAG)
        val images = listOf(
            image("img_category", CATEGORY_IMAGE_TAG),
            image("img_square", SQUARE_CATEGORY_IMAGE_TAG),
            curated,
            image("img_logged_out_square", LOGGED_OUT_SQUARE_CATEGORY_IMAGE_TAG),
        )

        assertThat(AeoArticleImageResolver.resolveImage(images)).isEqualTo(curated)
    }

    @Test
    fun `follows the tag priority order when the curated tag is absent`() {
        val loggedOutSquare = image("img_logged_out_square", LOGGED_OUT_SQUARE_CATEGORY_IMAGE_TAG)
        val images = listOf(
            image("img_category", CATEGORY_IMAGE_TAG),
            image("img_square", SQUARE_CATEGORY_IMAGE_TAG),
            loggedOutSquare,
        )

        assertThat(AeoArticleImageResolver.resolveImage(images)).isEqualTo(loggedOutSquare)
    }

    @Test
    fun `prefers the square tag over the category tag`() {
        val square = image("img_square", SQUARE_CATEGORY_IMAGE_TAG)
        val images = listOf(
            image("img_category", CATEGORY_IMAGE_TAG),
            square,
        )

        assertThat(AeoArticleImageResolver.resolveImage(images)).isEqualTo(square)
    }

    @Test
    fun `ranks an image by its highest-priority tag when it carries several`() {
        val multiTagged = image(
            "img_multi",
            CATEGORY_IMAGE_TAG,
            SQUARE_CATEGORY_IMAGE_TAG,
        )
        val images = listOf(
            image("img_category", CATEGORY_IMAGE_TAG),
            multiTagged,
        )

        assertThat(AeoArticleImageResolver.resolveImage(images)).isEqualTo(multiTagged)
    }

    @Test
    fun `treats non-prioritized tags as the lowest priority bucket`() {
        // PORTRAIT_CATEGORY_IMAGE_TAG is not in the priority list, so it shares the lowest bucket
        // with untagged images and the CATEGORY tag must win.
        val category = image("img_category", CATEGORY_IMAGE_TAG)
        val images = listOf(
            image("img_portrait", PORTRAIT_CATEGORY_IMAGE_TAG),
            category,
        )

        assertThat(AeoArticleImageResolver.resolveImage(images)).isEqualTo(category)
    }

    @Test
    fun `breaks ties deterministically by token regardless of input order`() {
        val a = image("img_aaa")
        val b = image("img_bbb")
        val c = image("img_ccc")

        // No image carries a prioritized tag, so all share the lowest bucket and the token tiebreak
        // decides the winner consistently across different input orderings.
        assertThat(AeoArticleImageResolver.resolveImage(listOf(c, a, b))).isEqualTo(a)
        assertThat(AeoArticleImageResolver.resolveImage(listOf(b, c, a))).isEqualTo(a)
        assertThat(AeoArticleImageResolver.resolveImage(listOf(a, b, c))).isEqualTo(a)
    }

    @Test
    fun `breaks ties by token within the same prioritized tag bucket`() {
        val first = image("img_aaa", CATEGORY_IMAGE_TAG)
        val second = image("img_bbb", CATEGORY_IMAGE_TAG)

        assertThat(AeoArticleImageResolver.resolveImage(listOf(second, first))).isEqualTo(first)
    }

    @Test
    fun `breaks ties by url when images have no token`() {
        val a = imageWithUrl("https://cdn.example.com/a.jpg")
        val b = imageWithUrl("https://cdn.example.com/b.jpg")
        val c = imageWithUrl("https://cdn.example.com/c.jpg")

        // None of the images carry a token, so determinism must come from the URL tiebreak and the
        // chosen image must not depend on the input ordering.
        assertThat(AeoArticleImageResolver.resolveImage(listOf(c, a, b))).isEqualTo(a)
        assertThat(AeoArticleImageResolver.resolveImage(listOf(b, c, a))).isEqualTo(a)
        assertThat(AeoArticleImageResolver.resolveImage(listOf(a, b, c))).isEqualTo(a)
    }

    @Test
    fun `falls back to optimizedUrl when token and url are both absent`() {
        val a = Image(optimizedUrl = "https://cdn.example.com/opt-a.jpg")
        val b = Image(optimizedUrl = "https://cdn.example.com/opt-b.jpg")

        assertThat(AeoArticleImageResolver.resolveImage(listOf(b, a))).isEqualTo(a)
    }

    private fun image(token: String, vararg tags: String): Image = Image(token = token, tags = tags.toList())

    private fun imageWithUrl(url: String): Image = Image(url = url)
}
