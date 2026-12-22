package com.faire.catalogs.localization.service

import com.faire.brand.BrandCatalogLocaleKeyProvider
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.localization.DynamoLocalizationSourceLocaleResolver
import com.faire.localization.LocaleKey
import com.faire.product.OwningBrandCache
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Catalogs-specific source locale resolver for DynamoDB localization writes.
 *
 * The default [com.faire.core.localization.persistence.CurrentUserSourceLocaleResolver]
 * resolves the source locale from @CurrentUser ActionScoped<LocaleKey>, which only works
 * when the entity update happens within an action-scoped request context.
 *
 * Catalogs can do better because brand context is available on the entity itself (via the
 * product token → owning brand cache). The listener also fires from jobs and backfills where
 * @CurrentUser is not bound, so falling back to entity-driven resolution is essential.
 *
 * Fallback chain (inherited from [BrandCatalogLocaleKeyProvider]):
 * 1. Brand's catalogBuildLocaleKey (if owning brand found for product)
 * 2. @CurrentUser ActionScoped<LocaleKey> (if bound in the current scope)
 * 3. LocaleKey.ENGLISH (default)
 */
@Singleton
internal class CatalogsDynamoLocalizationSourceLocaleResolver @Inject constructor(
    private val owningBrandCache: OwningBrandCache,
    private val brandCatalogLocaleKeyProvider: BrandCatalogLocaleKeyProvider,
) : DynamoLocalizationSourceLocaleResolver {
    /**
     * Resolves the source locale for catalogs entities.
     *
     * Currently only handles PRODUCT-rooted entities (Phase 2 scope). For other token types,
     * or when the owning brand cache returns null, delegates to the provider's session-scoped
     * fallback chain.
     */
    override fun resolve(rootToken: Token<*>): LocaleKey {
        return when (rootToken.type()) {
            TokenType.PRODUCT -> {
                val productToken = rootToken.id.toToken<PRODUCT>()
                val brandToken = owningBrandCache.getOwningBrandOrNull(productToken)
                if (brandToken != null) {
                    brandCatalogLocaleKeyProvider.getDefaultLocaleKey(brandToken)
                } else {
                    brandCatalogLocaleKeyProvider.getDefaultLocaleKeyForCurrentSession()
                }
            }
            else -> brandCatalogLocaleKeyProvider.getDefaultLocaleKeyForCurrentSession()
        }
    }
}
