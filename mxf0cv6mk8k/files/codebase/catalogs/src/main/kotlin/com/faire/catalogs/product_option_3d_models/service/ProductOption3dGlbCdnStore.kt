package com.faire.catalogs.product_option_3d_models.service

import com.faire.cdn.CdnBackendBucket
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION_3D_MODEL
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.images.ImagesCdnHostProvider
import jakarta.inject.Inject
import jakarta.inject.Singleton
import okhttp3.HttpUrl

@Singleton
@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class ProductOption3dGlbCdnStore @Inject internal constructor(
    private val cdnBackendBucket: CdnBackendBucket,
    private val imagesCdnHostProvider: ImagesCdnHostProvider,
) {
    fun put(
        token: Token<PRODUCT_OPTION_3D_MODEL>,
        glbBytes: ByteArray,
    ): ProductOption3dGlbCdnObject {
        val s3Key = s3Key(token)
        cdnBackendBucket.putImage(
            s3Key,
            glbBytes,
            ProductOption3dGlbUploadValidator.GLB_CONTENT_TYPE,
        )
        return ProductOption3dGlbCdnObject(
            s3Key = s3Key,
            cdnUrl = ProductOption3dGlbCdnUrls.url(imagesCdnHostProvider.cdnHost, s3Key),
        )
    }

    fun delete(s3Key: String) {
        cdnBackendBucket.deleteImage(s3Key)
    }

    companion object {
        fun s3Key(token: Token<PRODUCT_OPTION_3D_MODEL>): String = "product-3d/${token.id}.glb"
    }
}

internal object ProductOption3dGlbCdnUrls {
    fun url(cdnHost: HttpUrl, s3Key: String): String =
        cdnHost.newBuilder()
            .addPathSegments(s3Key)
            .build()
            .toString()
}

internal data class ProductOption3dGlbCdnObject(
    val s3Key: String,
    val cdnUrl: String,
)
