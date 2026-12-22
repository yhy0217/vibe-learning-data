package com.faire.catalogs.product_option_3d_models.service

import com.faire.catalogs.product_option_3d_models.persistence.entities.DbProductOption3dModel
import com.faire.catalogs.product_option_3d_models.persistence.entities.ProductOption3dModelSource
import com.faire.catalogs.product_option_3d_models.persistence.entities.ProductOption3dModelState
import com.faire.catalogs.products.settings.Product3dModelsSettings.MAX_PRODUCT_3D_MODEL_GLB_BYTES
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.PRODUCT_OPTION_3D_MODEL
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.proto.catalogs.ProductOption3dModel
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton
import okio.BufferedSource

private val logger = Logger.getLogger(ProductArea.PRODUCT_PAGE)

@Singleton
@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class ProductOption3dModelUploader @Inject internal constructor(
    private val transactor: Transactor,
    private val writeAccess: ProductOption3dModelWriteAccess,
    private val factory: DbProductOption3dModel.Factory,
    private val cdnStore: ProductOption3dGlbCdnStore,
    private val protoAdapter: ProductOption3dModelProtoAdapter,
    private val settings: Settings,
) {
    fun upload(
        brandToken: Token<BRAND>,
        productOptionToken: Token<PRODUCT_OPTION>,
        glbBody: BufferedSource,
        contentType: String?,
    ): ProductOption3dModel {
        val optionIdentity = writeAccess.requireWritableOption(
            brandToken = brandToken,
            productOptionToken = productOptionToken,
        )
        val glbBytes = ProductOption3dGlbUploadValidator.validateProductOption3dGlb(
            glbBody = glbBody,
            contentType = contentType,
            maxBytes = settings.get(MAX_PRODUCT_3D_MODEL_GLB_BYTES),
        )

        val modelToken = Token.generate<PRODUCT_OPTION_3D_MODEL>()
        val storedGlb = cdnStore.put(modelToken, glbBytes)

        return insertPublishedModel(
            modelToken = modelToken,
            brandToken = optionIdentity.brandToken,
            productToken = optionIdentity.productToken,
            productOptionToken = productOptionToken,
            storedGlb = storedGlb,
        )
    }

    private fun insertPublishedModel(
        modelToken: Token<PRODUCT_OPTION_3D_MODEL>,
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
        productOptionToken: Token<PRODUCT_OPTION>,
        storedGlb: ProductOption3dGlbCdnObject,
    ): ProductOption3dModel {
        return try {
            transactor.callPrimary { session ->
                writeAccess.softDeleteExisting(session, productOptionToken)
                val dbProductOption3dModel = factory.create(
                    session = session,
                    token = modelToken,
                    brandToken = brandToken,
                    productToken = productToken,
                    productOptionToken = productOptionToken,
                    state = ProductOption3dModelState.PUBLISHED,
                    source = ProductOption3dModelSource.BRAND_UPLOADED,
                    glbS3Key = storedGlb.s3Key,
                    glbCdnUrl = storedGlb.cdnUrl,
                )
                protoAdapter.toProto(session, dbProductOption3dModel)
            }
        } catch (e: Exception) {
            deleteOrphanedGlb(storedGlb.s3Key, e)
            throw e
        }
    }

    private fun deleteOrphanedGlb(s3Key: String, insertFailure: Exception) {
        try {
            cdnStore.delete(s3Key)
        } catch (deleteFailure: Exception) {
            insertFailure.addSuppressed(deleteFailure)
            logger.error(
                deleteFailure,
                "Failed to delete orphaned 3D model GLB after insert failure",
                CustomLogDetails.metadata("s3Key" to s3Key),
            )
        }
    }
}
