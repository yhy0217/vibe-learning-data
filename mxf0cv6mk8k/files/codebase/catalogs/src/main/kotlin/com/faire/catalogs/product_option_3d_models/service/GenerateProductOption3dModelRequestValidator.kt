@file:TagProductArea(ProductArea.PRODUCT_PAGE)

package com.faire.catalogs.product_option_3d_models.service

import com.faire.api.ApiException.Companion.badRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.catalogs.GenerateProductOption3dModelRequest
import java.net.URI

internal object GenerateProductOption3dModelRequestValidator {
    const val FRONT_IMAGE_URL_REQUIRED = "frontImageUrl is required"
    const val HTTPS_IMAGE_URLS_REQUIRED = "Image URLs must be HTTPS"
    const val AT_LEAST_TWO_VIEWS_REQUIRED = "At least two views are required"

    fun validate(
        request: GenerateProductOption3dModelRequest,
    ): ValidatedGenerateProductOption3dViews {
        val frontImageUrl = request.frontImageUrl.normalizedUrl()
            ?: throw badRequest(FRONT_IMAGE_URL_REQUIRED)
        val leftImageUrl = request.leftImageUrl.normalizedUrl()
        val backImageUrl = request.backImageUrl.normalizedUrl()
        val rightImageUrl = request.rightImageUrl.normalizedUrl()

        val imageUrls = listOfNotNull(frontImageUrl, leftImageUrl, backImageUrl, rightImageUrl)
        if (imageUrls.any { !isHttpsUrl(it) }) {
            throw badRequest(HTTPS_IMAGE_URLS_REQUIRED)
        }
        if (imageUrls.size < 2) {
            throw badRequest(AT_LEAST_TWO_VIEWS_REQUIRED)
        }

        return ValidatedGenerateProductOption3dViews(
            frontImageUrl = frontImageUrl,
            leftImageUrl = leftImageUrl,
            backImageUrl = backImageUrl,
            rightImageUrl = rightImageUrl,
        )
    }
}

internal data class ValidatedGenerateProductOption3dViews(
    val frontImageUrl: String,
    val leftImageUrl: String?,
    val backImageUrl: String?,
    val rightImageUrl: String?,
)

private fun String?.normalizedUrl(): String? {
    val trimmed = this?.trim().orEmpty()
    return trimmed.ifEmpty { null }
}

private fun isHttpsUrl(value: String): Boolean {
    val uri = try {
        URI(value)
    } catch (_: Exception) {
        return false
    }
    return uri.scheme.equals("https", ignoreCase = true) && !uri.host.isNullOrBlank()
}
