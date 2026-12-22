package com.faire.catalogs.product_option_3d_models.service

import com.faire.cdn.CdnBackendBucket
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION_3D_MODEL
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.images.ImagesCdnHostProvider
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.io.InputStream

private const val PRERELEASE_CDN_HOST = "https://cdn.prerelease.faire.dev/"

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class ProductOption3dGlbCdnStoreTest {
    @Test
    fun `puts the GLB on the CDN without a fastly prefix`() {
        val fakeCdnBackendBucket = FakeCdnBackendBucket()
        val store = ProductOption3dGlbCdnStore(
            fakeCdnBackendBucket,
            FixedImagesCdnHostProvider(PRERELEASE_CDN_HOST.toHttpUrl()),
        )
        val token = Token.generate<PRODUCT_OPTION_3D_MODEL>()
        val glbBytes = validGlbBytes()

        val stored = store.put(token, glbBytes)

        with(stored) {
            assertThat(s3Key).isEqualTo("product-3d/${token.id}.glb")
            assertThat(cdnUrl).isEqualTo("${PRERELEASE_CDN_HOST}product-3d/${token.id}.glb")
            assertThat(s3Key).doesNotContain("fastly")
        }
        with(fakeCdnBackendBucket) {
            assertThat(uploadedFileName).isEqualTo(stored.s3Key)
            assertThat(uploadedBytes).isEqualTo(glbBytes)
            assertThat(uploadedContentType)
                .isEqualTo(ProductOption3dGlbUploadValidator.GLB_CONTENT_TYPE)
        }
    }

    @Test
    fun `deletes the GLB from the CDN by s3 key`() {
        val fakeCdnBackendBucket = FakeCdnBackendBucket()
        val store = ProductOption3dGlbCdnStore(
            fakeCdnBackendBucket,
            FixedImagesCdnHostProvider(PRERELEASE_CDN_HOST.toHttpUrl()),
        )
        val token = Token.generate<PRODUCT_OPTION_3D_MODEL>()
        val s3Key = ProductOption3dGlbCdnStore.s3Key(token)

        store.delete(s3Key)

        assertThat(fakeCdnBackendBucket.deletedFileName).isEqualTo(s3Key)
    }
}

private fun validGlbBytes(): ByteArray {
    val glbBytes = ByteArray(12)
    glbBytes[0] = 0x67
    glbBytes[1] = 0x6C
    glbBytes[2] = 0x54
    glbBytes[3] = 0x46
    glbBytes[4] = 0x02
    return glbBytes
}

private class FixedImagesCdnHostProvider(
    override val cdnHost: HttpUrl,
) : ImagesCdnHostProvider

private class FakeCdnBackendBucket : CdnBackendBucket {
    var uploadedFileName: String? = null
    var uploadedBytes: ByteArray? = null
    var uploadedContentType: String? = null
    var deletedFileName: String? = null

    override fun putImage(fileName: String, imageBytes: ByteArray, contentType: String) {
        uploadedFileName = fileName
        uploadedBytes = imageBytes
        uploadedContentType = contentType
    }

    override fun putImageConditional(fileName: String, imageBytes: ByteArray, contentType: String): Boolean {
        putImage(fileName, imageBytes, contentType)
        return true
    }

    override fun deleteImage(fileName: String) {
        deletedFileName = fileName
    }

    override fun <T> getImage(fileName: String, inputStreamProcessor: (InputStream) -> T?): T? = null
}
