package com.faire.catalogs.product_option_3d_models.service

import com.faire.api.ApiException.Companion.notFound
import com.faire.catalogs.persistence.queries.ProductOptionQueries
import com.faire.catalogs.product_option_3d_models.persistence.entities.DbProductOption3dModel
import com.faire.catalogs.product_option_3d_models.persistence.queries.ProductOption3dModelQueries
import com.faire.catalogs.products.settings.Product3dModelsSettings.ENABLE_PRODUCT_3D_MODELS_260914
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

internal data class ProductOptionIdentity(
    val brandToken: Token<BRAND>,
    val productToken: Token<PRODUCT>,
)

@Singleton
@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class ProductOption3dModelWriteAccess @Inject internal constructor(
    private val transactor: Transactor,
    private val settings: Settings,
) {
    fun requireWritableOption(
        brandToken: Token<BRAND>,
        productOptionToken: Token<PRODUCT_OPTION>,
    ): ProductOptionIdentity {
        if (!settings.get(brandToken, ENABLE_PRODUCT_3D_MODELS_260914)) {
            throw notFound()
        }

        return transactor.callPrimaryReadOnly { session ->
            val dbCatalogProductOption = ProductOptionQueries.findByTokenOrNull(session, productOptionToken)
                ?: throw notFound()
            if (dbCatalogProductOption.brandToken != brandToken) {
                throw notFound()
            }
            if (dbCatalogProductOption.states.isDeleted) {
                throw notFound()
            }
            ProductOptionIdentity(
                brandToken = dbCatalogProductOption.brandToken,
                productToken = dbCatalogProductOption.productToken,
            )
        }
    }

    fun softDeleteExisting(
        session: WriteSession,
        productOptionToken: Token<PRODUCT_OPTION>,
    ): DbProductOption3dModel? {
        val dbProductOption3dModel = ProductOption3dModelQueries.singleOrNullByProductOptionTokenForUpdate(
            session = session,
            productOptionToken = productOptionToken,
        )
        dbProductOption3dModel?.softDelete(session)
        return dbProductOption3dModel
    }
}
