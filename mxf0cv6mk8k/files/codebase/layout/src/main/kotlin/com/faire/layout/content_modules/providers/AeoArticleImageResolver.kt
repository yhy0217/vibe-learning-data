package com.faire.layout.content_modules.providers

import com.faire.images.ImageTags.CATEGORY_IMAGE_TAG
import com.faire.images.ImageTags.CURATED_LOGGED_OUT_CATEGORY_LANDSCAPE_NAV_IMAGE_TAG
import com.faire.images.ImageTags.LOGGED_OUT_SQUARE_CATEGORY_IMAGE_TAG
import com.faire.images.ImageTags.SQUARE_CATEGORY_IMAGE_TAG
import com.faire.proto.data.Image

/**
 * Selects the single [Image] that best represents an AEO article, given the full list of images on
 * the category the article maps to.
 *
 * An image is ranked by the most preferred tag it carries (see [PRIORITIZED_IMAGE_TAGS]). Images
 * with none of those tags — including images that only carry the other, lower-priority tags in
 * [com.faire.images.ImageTags] — all share the lowest rank. Within a rank, ties are broken by the
 * image's stable identity fields (see [resolveImage]) so that repeated calls over the same images
 * always return the same result regardless of the input ordering.
 */
internal object AeoArticleImageResolver {
    // Listed from most preferred (first) to least preferred (last). Any tag not in this list is
    // treated as the lowest priority.
    private val PRIORITIZED_IMAGE_TAGS = listOf(
        CURATED_LOGGED_OUT_CATEGORY_LANDSCAPE_NAV_IMAGE_TAG,
        LOGGED_OUT_SQUARE_CATEGORY_IMAGE_TAG,
        SQUARE_CATEGORY_IMAGE_TAG,
        CATEGORY_IMAGE_TAG,
    )

    fun resolveImage(images: List<Image>): Image? =
        // `token`, `url` and `optimizedUrl` are all optional on the Image proto, so no single one is
        // a reliable tie-breaker on its own (e.g. URL-only images carry no token). Chaining them
        // keeps selection deterministic as long as any of them differs between two images.
        images.minWithOrNull(
            compareBy(
                { priorityOf(it) },
                { it.token.orEmpty() },
                { it.url.orEmpty() },
                { it.optimizedUrl.orEmpty() },
            ),
        )

    // Lower is more preferred. Returns the position of the image's best tag in the priority list,
    // or a value past the end of the list when the image has none of the prioritized tags.
    private fun priorityOf(image: Image): Int {
        val bestTagIndex = PRIORITIZED_IMAGE_TAGS.indexOfFirst { tag -> tag in image.tags }
        return if (bestTagIndex == -1) PRIORITIZED_IMAGE_TAGS.size else bestTagIndex
    }
}
