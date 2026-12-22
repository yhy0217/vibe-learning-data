package com.faire.layout.category_page.global_layout_recommenders.logged_out

import com.faire.browse.algotorial.util.HexColor
import com.faire.core.protos.getFirstImageByTags
import com.faire.images.ImageTags.CURATED_LOGGED_OUT_CATEGORY_LANDSCAPE_NAV_IMAGE_TAG
import com.faire.proto.data.Category
import com.faire.proto.data.Image
import com.faire.proto.slate.foundations.Color
import kotlin.math.absoluteValue

object C2HeaderStyleResolver {
    fun backgroundColor(pathIdentifier: String): Color = paletteEntry(pathIdentifier).slateColor

    fun backgroundHexColor(pathIdentifier: String): HexColor = paletteEntry(pathIdentifier).hexColor

    fun textColor(pathIdentifier: String): Color = paletteEntry(pathIdentifier).textColor

    fun bannerImage(category: Category): Image? =
        category.getFirstImageByTags(listOf(CURATED_LOGGED_OUT_CATEGORY_LANDSCAPE_NAV_IMAGE_TAG))?.let { image ->
            Image(
                url = image.url,
                altText = category.name,
            )
        }

    private fun paletteEntry(pathIdentifier: String): C2BackgroundColor =
        C2BackgroundColor.entries[pathIdentifier.hashCode().absoluteValue % C2BackgroundColor.entries.size]

    private enum class C2BackgroundColor(
        val slateColor: Color,
        val hexColor: HexColor,
        val textColor: Color,
    ) {
        OLIVE(Color.EXPRESSIVE_SURFACE_OLIVE, HexColor("#595604"), Color.TEXT_PRIMARY_INVERSE),
        EGGPLANT(Color.EXPRESSIVE_SURFACE_EGGPLANT, HexColor("#41252A"), Color.TEXT_PRIMARY_INVERSE),
        EARTH(Color.EXPRESSIVE_SURFACE_EARTH, HexColor("#453200"), Color.TEXT_PRIMARY_INVERSE),
    }
}
