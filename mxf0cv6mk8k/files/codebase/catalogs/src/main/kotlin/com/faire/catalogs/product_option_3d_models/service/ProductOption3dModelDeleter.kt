package com.faire.catalogs.product_option_3d_models.service

import com.faire.api.ApiException.Companion.notFound
import com.faire.catalogs.product_option_3d_models.persistence.queries.ProductOption3dModelQueries
import com.faire.catalogs.products.settings.Product3dModelsSettings.ENABLE_PRODUCT_3D_MODELS_260914
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT_OPTION_3D_MODEL
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class ProductOption3dModelDeleter @Inject internal constructor(
    private val transactor: Transactor,
    private val settings: Settings,
) {
    fun softDelete(
        brandToken: Token<BRAND>?,
        modelToken: Token<PRODUCT_OPTION_3D_MODEL>,
    ) {
        transactor.callPrimary { session ->
            val dbProductOption3dModel =
                ProductOption3dModelQueries.findByTokenOrNullForUpdate(session, modelToken) ?: throw notFound()
            if (dbProductOption3dModel.isDeleted) {
                throw notFound()
            }
            if (brandToken != null && dbProductOption3dModel.brandToken != brandToken) {
                throw notFound()
            }
            if (!settings.get(dbProductOption3dModel.brandToken, ENABLE_PRODUCT_3D_MODELS_260914)) {
                throw notFound()
            }

            dbProductOption3dModel.softDelete(session)
        }
    }
}
