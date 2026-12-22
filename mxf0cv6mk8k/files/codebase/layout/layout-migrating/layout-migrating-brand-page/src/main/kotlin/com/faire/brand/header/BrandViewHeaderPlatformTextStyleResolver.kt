package com.faire.brand.header

import com.faire.core.session.RequestInformation
import com.faire.proto.data.TextStyleType

internal object BrandViewHeaderPlatformTextStyleResolver {
    fun forRequest(requestInformation: RequestInformation?): TextStyleType =
        if (requestInformation.isMobileWebOrApp()) {
            TextStyleType.LABEL
        } else {
            TextStyleType.PARAGRAPH
        }
}

private fun RequestInformation?.isMobileWebOrApp(): Boolean =
    this != null && (isMobileApp || userAgent?.getMobileOperatingSystemIfExists() != null)
