package com.faire.catalogs.bulk_products.settings

import com.faire.catalogs.bulk_products.settings.CatalogsBulkProductsSetting.ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.product.ProductsTableDatabaseConstraints.NAME_MAX_LENGTH
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
class ProductNameMaxLengthResolver @Inject internal constructor(
    private val settings: Settings,
) {
    fun maxLength(brandToken: Token<BRAND>?): Int {
        if (brandToken == null) return LEGACY_MAX_LENGTH
        return if (settings.get(brandToken, ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008)) {
            NAME_MAX_LENGTH
        } else {
            LEGACY_MAX_LENGTH
        }
    }

    companion object {
        const val LEGACY_MAX_LENGTH = 60
    }
}
