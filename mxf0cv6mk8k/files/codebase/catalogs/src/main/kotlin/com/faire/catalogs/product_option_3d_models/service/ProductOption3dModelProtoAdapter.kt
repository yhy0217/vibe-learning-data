package com.faire.catalogs.product_option_3d_models.service

import com.faire.catalogs.product_option_3d_models.persistence.entities.DbProductOption3dModel
import com.faire.catalogs.product_option_3d_models.persistence.entities.ProductOption3dModelSource
import com.faire.catalogs.product_option_3d_models.persistence.entities.ProductOption3dModelState
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.images.ImagesCdnHostProvider
import com.faire.persistence.ReadSession
import com.faire.proto.catalogs.ProductOption3dModel
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class ProductOption3dModelProtoAdapter @Inject internal constructor(
    private val imagesCdnHostProvider: ImagesCdnHostProvider,
) {
    fun toProto(
        session: ReadSession,
        dbProductOption3dModel: DbProductOption3dModel,
    ): ProductOption3dModel {
        val glbCdnUrl = dbProductOption3dModel.glbS3Key?.let { s3Key ->
            ProductOption3dGlbCdnUrls.url(imagesCdnHostProvider.cdnHost, s3Key)
        }
        return ProductOption3dModel(
            token = dbProductOption3dModel.token.id,
            brandToken = dbProductOption3dModel.brandToken.id,
            productToken = dbProductOption3dModel.productToken.id,
            productOptionToken = dbProductOption3dModel.productOptionToken.id,
            state = dbProductOption3dModel.state.toProto(),
            glbCdnUrl = glbCdnUrl,
            source = dbProductOption3dModel.source.toProto(),
            firstPublishedAt = dbProductOption3dModel.createdAt.millis.takeIf {
                dbProductOption3dModel.state == ProductOption3dModelState.PUBLISHED &&
                    glbCdnUrl != null
            },
            createdAt = dbProductOption3dModel.createdAt.millis,
            updatedAt = dbProductOption3dModel.updatedAt.millis,
        )
    }
}

private fun ProductOption3dModelState.toProto(): ProductOption3dModel.State = when (this) {
    ProductOption3dModelState.PUBLISHED -> ProductOption3dModel.State.PUBLISHED
    ProductOption3dModelState.GENERATING -> ProductOption3dModel.State.GENERATING
    ProductOption3dModelState.ERROR -> ProductOption3dModel.State.ERROR
}

private fun ProductOption3dModelSource.toProto(): ProductOption3dModel.Source = when (this) {
    ProductOption3dModelSource.BRAND_UPLOADED -> ProductOption3dModel.Source.BRAND_UPLOADED
    ProductOption3dModelSource.GENERATED_FROM_IMAGES -> ProductOption3dModel.Source.GENERATED_FROM_IMAGES
}
