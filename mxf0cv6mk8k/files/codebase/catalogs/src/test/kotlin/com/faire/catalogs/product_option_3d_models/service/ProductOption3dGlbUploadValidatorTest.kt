package com.faire.catalogs.product_option_3d_models.service

import com.faire.api.isBadRequest
import com.faire.catalogs.product_option_3d_models.service.ProductOption3dGlbUploadValidator.GLB_CONTENT_TYPE
import com.faire.catalogs.product_option_3d_models.service.ProductOption3dGlbUploadValidator.GLB_TOO_LARGE_MESSAGE
import com.faire.catalogs.product_option_3d_models.service.ProductOption3dGlbUploadValidator.INVALID_CONTENT_TYPE_MESSAGE
import com.faire.catalogs.product_option_3d_models.service.ProductOption3dGlbUploadValidator.INVALID_GLB_MESSAGE
import com.faire.catalogs.product_option_3d_models.service.ProductOption3dGlbUploadValidator.OCTET_STREAM_CONTENT_TYPE
import com.faire.catalogs.product_option_3d_models.service.ProductOption3dGlbUploadValidator.validateProductOption3dGlb
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import okio.Buffer
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class ProductOption3dGlbUploadValidatorTest {
    @Test
    fun `accepts a GLB with model gltf-binary content type`() {
        val glbBytes = validGlbBytes()

        val result = validateProductOption3dGlb(
            glbBody = Buffer().write(glbBytes),
            contentType = GLB_CONTENT_TYPE,
            maxBytes = MAX_BYTES,
        )

        assertThat(result).isEqualTo(glbBytes)
    }

    @Test
    fun `accepts a GLB with octet-stream content type`() {
        val glbBytes = validGlbBytes()

        val result = validateProductOption3dGlb(
            glbBody = Buffer().write(glbBytes),
            contentType = OCTET_STREAM_CONTENT_TYPE,
            maxBytes = MAX_BYTES,
        )

        assertThat(result).isEqualTo(glbBytes)
    }

    @Test
    fun `accepts content type with parameters`() {
        val glbBytes = validGlbBytes()

        val result = validateProductOption3dGlb(
            glbBody = Buffer().write(glbBytes),
            contentType = "$GLB_CONTENT_TYPE; charset=binary",
            maxBytes = MAX_BYTES,
        )

        assertThat(result).isEqualTo(glbBytes)
    }

    @Test
    fun `rejects a missing content type`() {
        assertThatThrownBy {
            validateProductOption3dGlb(
                glbBody = Buffer().write(validGlbBytes()),
                contentType = null,
                maxBytes = MAX_BYTES,
            )
        }.isBadRequest(INVALID_CONTENT_TYPE_MESSAGE)
    }

    @Test
    fun `rejects a non-glb content type`() {
        assertThatThrownBy {
            validateProductOption3dGlb(
                glbBody = Buffer().write(validGlbBytes()),
                contentType = "application/json",
                maxBytes = MAX_BYTES,
            )
        }.isBadRequest(INVALID_CONTENT_TYPE_MESSAGE)
    }

    @Test
    fun `rejects bytes that are too small to be a GLB`() {
        assertThatThrownBy {
            validateProductOption3dGlb(
                glbBody = Buffer().write(byteArrayOf(0x67, 0x6C, 0x54, 0x46)),
                contentType = GLB_CONTENT_TYPE,
                maxBytes = MAX_BYTES,
            )
        }.isBadRequest(INVALID_GLB_MESSAGE)
    }

    @Test
    fun `rejects bytes without the GLB magic header`() {
        assertThatThrownBy {
            validateProductOption3dGlb(
                glbBody = Buffer().write(ByteArray(24)),
                contentType = GLB_CONTENT_TYPE,
                maxBytes = MAX_BYTES,
            )
        }.isBadRequest(INVALID_GLB_MESSAGE)
    }

    @Test
    fun `accepts a GLB when the max size is Int MAX_VALUE`() {
        val glbBytes = validGlbBytes()

        val result = validateProductOption3dGlb(
            glbBody = Buffer().write(glbBytes),
            contentType = GLB_CONTENT_TYPE,
            maxBytes = Int.MAX_VALUE,
        )

        assertThat(result).isEqualTo(glbBytes)
    }

    @Test
    fun `rejects a body larger than the max size`() {
        assertThatThrownBy {
            validateProductOption3dGlb(
                glbBody = Buffer().write(ByteArray(21)),
                contentType = GLB_CONTENT_TYPE,
                maxBytes = 20,
            )
        }.isBadRequest(GLB_TOO_LARGE_MESSAGE)
    }
}

private const val MAX_BYTES = 50 * 1024 * 1024

private fun validGlbBytes(): ByteArray {
    val glbBytes = ByteArray(12)
    glbBytes[0] = 0x67
    glbBytes[1] = 0x6C
    glbBytes[2] = 0x54
    glbBytes[3] = 0x46
    return glbBytes
}
