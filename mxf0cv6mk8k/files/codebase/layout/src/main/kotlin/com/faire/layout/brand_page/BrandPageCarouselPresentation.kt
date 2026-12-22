package com.faire.layout.brand_page

import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.proto.data.WebClientSize

/**
 * Presentation capabilities a Brand Page compiler exposes to shared carousel recommenders when
 * component construction depends on the hosting layout before post-conversion slot decoration.
 */
internal interface BrandPageCarouselPresentation {
    val extraCarouselTilesPerSlideAboveMobile: Int
        get() = 0

    val renderFaireSourceAsInlineCarousel: Boolean
        get() = false

    object Default : BrandPageCarouselPresentation
}

internal fun BrandPageCarouselPresentation.visibleTileCount(viewport: WebClientSize, visibleTileCount: Int): Int {
    return if (viewport != WebClientSize.MOBILE) {
        visibleTileCount + extraCarouselTilesPerSlideAboveMobile
    } else {
        visibleTileCount
    }
}

internal val LayoutCompilerContext.brandPageCarouselPresentation: BrandPageCarouselPresentation
    get() = layoutCompiler as? BrandPageCarouselPresentation ?: BrandPageCarouselPresentation.Default
