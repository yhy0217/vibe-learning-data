package com.faire.catalogs.products.backfill

import com.faire.brand.BrandCatalogLocaleKeyProvider
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT_CUSTOMIZATION
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.CUSTOMIZABLE_PRODUCTS)

@Singleton
@TagProductArea(ProductArea.CUSTOMIZABLE_PRODUCTS)
internal class CustomizationAuthoringLocaleResolver @Inject internal constructor(
    private val brandCatalogLocaleKeyProvider: BrandCatalogLocaleKeyProvider,
) {
    fun resolve(
        customizationToken: Token<PRODUCT_CUSTOMIZATION>,
        brandToken: Token<BRAND>,
        originalLocaleKey: LocaleKey?,
    ): LocaleKey = originalLocaleKey ?: run {
        logger.warn(
            "Customization ${customizationToken.id} has no authoring locale; " +
                "falling back to the catalog locale of brand ${brandToken.id}",
        )
        brandCatalogLocaleKeyProvider.getDefaultLocaleKey(brandToken)
    }
}
