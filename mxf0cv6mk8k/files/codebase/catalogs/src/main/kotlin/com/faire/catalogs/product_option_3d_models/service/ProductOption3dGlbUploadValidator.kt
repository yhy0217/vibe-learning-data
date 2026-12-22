@file:TagProductArea(ProductArea.PRODUCT_PAGE)

package com.faire.catalogs.product_option_3d_models.service

import com.faire.api.ApiException.Companion.badRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import okio.BufferedSource

internal object ProductOption3dGlbUploadValidator {
    const val GLB_CONTENT_TYPE = "model/gltf-binary"
    const val OCTET_STREAM_CONTENT_TYPE = "application/octet-stream"

    const val INVALID_CONTENT_TYPE_MESSAGE = "Content-Type must be model/gltf-binary"
    const val GLB_TOO_LARGE_MESSAGE = "GLB file is too large"
    const val INVALID_GLB_MESSAGE = "File is not a valid GLB"

    private const val GLB_HEADER_SIZE = 12
    private val GLB_MAGIC = byteArrayOf(0x67, 0x6C, 0x54, 0x46)

    fun validateProductOption3dGlb(
        glbBody: BufferedSource,
        contentType: String?,
        maxBytes: Int,
    ): ByteArray {
        val normalizedContentType = contentType?.substringBefore(';')?.trim()?.lowercase()
        if (normalizedContentType != GLB_CONTENT_TYPE && normalizedContentType != OCTET_STREAM_CONTENT_TYPE) {
            throw badRequest(INVALID_CONTENT_TYPE_MESSAGE)
        }

        if (glbBody.request(maxBytes.toLong() + 1)) {
            throw badRequest(GLB_TOO_LARGE_MESSAGE)
        }

        val glbBytes = glbBody.readByteArray()
        if (!looksLikeGlb(glbBytes)) {
            throw badRequest(INVALID_GLB_MESSAGE)
        }
        return glbBytes
    }

    fun looksLikeGlb(glbBytes: ByteArray): Boolean {
        if (glbBytes.size < GLB_HEADER_SIZE) {
            return false
        }
        return glbBytes[0] == GLB_MAGIC[0] &&
            glbBytes[1] == GLB_MAGIC[1] &&
            glbBytes[2] == GLB_MAGIC[2] &&
            glbBytes[3] == GLB_MAGIC[3]
    }
}
