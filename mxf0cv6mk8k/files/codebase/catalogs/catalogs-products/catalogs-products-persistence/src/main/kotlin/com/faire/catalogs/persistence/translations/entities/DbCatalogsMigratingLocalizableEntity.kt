package com.faire.catalogs.persistence.translations.entities

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.localization.DbLocalizedEntity

/**
 * Interface for localizable entities migrating to and that will eventually be exclusively managed by
 * the catalogs service.
 *
 * At least one of [brandToken] or [productToken] must be non-null, otherwise the source of truth for the entity
 * cannot be determined.
 */
interface DbCatalogsMigratingLocalizableEntity<T : DbLocalizedEntity> : DbCatalogLocalizableEntity<T> {
    val brandToken: Token<BRAND>?
        get() = null

    val productToken: Token<PRODUCT>?
        get() = null
}
