@file:TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)

package com.faire.catalogs.product_templates.endpoint

import com.faire.api.ApiException.Companion.notFound
import com.faire.catalogs.product_templates.service.ProductTemplateManager
import com.faire.catalogs.products.settings.ProductTemplatesSetting.ENABLE_PRODUCT_TEMPLATES_260914
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_TEMPLATE
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionData
import com.faire.core.session.SessionDataProvider
import com.faire.proto.data.ProductTemplate
import com.faire.proto.data.TemplateField
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class ProductTemplateApiHelper @Inject constructor(
    private val sessionDataProvider: SessionDataProvider,
    private val settings: Settings,
    private val productTemplateManager: ProductTemplateManager,
) {
    fun createProductTemplate(
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
        name: String,
        includedFields: List<TemplateField>,
    ): ProductTemplate {
        checkAccess(brandToken)

        return productTemplateManager.createFromProduct(
            brandToken = brandToken,
            productToken = productToken,
            name = name,
            includedFields = includedFields,
        )
    }

    fun updateProductTemplate(
        brandToken: Token<BRAND>,
        token: Token<PRODUCT_TEMPLATE>,
        name: String?,
        includedFields: List<TemplateField>?,
    ): ProductTemplate {
        checkAccess(brandToken)

        return productTemplateManager.update(
            brandToken = brandToken,
            token = token,
            name = name,
            includedFields = includedFields,
        )
    }

    fun deleteProductTemplate(brandToken: Token<BRAND>, token: Token<PRODUCT_TEMPLATE>) {
        checkAccess(brandToken)

        productTemplateManager.delete(brandToken = brandToken, token = token)
    }

    fun listProductTemplates(brandToken: Token<BRAND>): List<ProductTemplate> {
        checkAccess(brandToken)

        return productTemplateManager.listForBrand(brandToken)
    }

    private fun checkAccess(brandToken: Token<BRAND>) {
        val sessionData = sessionDataProvider.getOrThrow()
        if (sessionData.brandToken != brandToken) {
            throw SessionData.sessionException()
        }

        if (!settings.get(brandToken, ENABLE_PRODUCT_TEMPLATES_260914)) {
            throw notFound(message = "Product templates are not enabled for this brand")
        }
    }
}
