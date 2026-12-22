package com.faire.brand.seams

import com.faire.proto.data.Image

/**
 * The brand's custom header settings, as already converted to wire images.
 */
data class BrandPageHeaderSettings(
    val color: String?,
    val bannerImage: Image?,
    val profileImage: Image?,
)
