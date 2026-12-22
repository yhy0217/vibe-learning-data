package com.faire.catalogs.bulk_products.service

import com.faire.catalogs.bulk_products.ProductColumnIdentifier
import com.faire.catalogs.bulk_products.service.LocaleKeyToColumnIdentifierMapper
import com.faire.core.session.CurrentUser
import com.faire.localization.LocaleKey
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScoped

private val FALLBACK_KEY_COLUMN_IDENTIFIER = ProductColumnIdentifier.PRODUCT_NAME

@Singleton
internal class KeyColumnProvider @Inject constructor(
    @CurrentUser private val localeKeyProvider: ActionScoped<LocaleKey>,
) {
    fun get(): ProductColumnIdentifier {
        val primaryLocaleKey = localeKeyProvider.get()

        return LocaleKeyToColumnIdentifierMapper
            .mapFromLocaleKeyToProductNameColumnIdentifier(primaryLocaleKey)
            ?: FALLBACK_KEY_COLUMN_IDENTIFIER
    }

  /*
   * This is a temporary function to be used until the brand catalog control project is complete.
   * It's purpose is to guarantee forwards and backwards compatibility for uploads. For example,
   * if an upload is created with the PRODUCT_NAME column and then the setting is turned on
   * for an English brand, then the key column will be PRODUCT_NAME_ENGLISH which would prevent
   * that existing upload from going through; hence, why we have a fallback key column which is
   * PRODUCT_NAME in this case. The other case is we have the setting on for an English brand when
   * they create a bulk upload, this bulk upload will have a key column of PRODUCT_NAME_ENGLISH. But if we
   * turn the setting off, then the key column we'll look for is PRODUCT_NAME, so we'll need a fallback
   * of PRODUCT_NAME_ENGLISH to prevent the bulk upload from failing.
   */
    fun getFallback(): ProductColumnIdentifier = FALLBACK_KEY_COLUMN_IDENTIFIER
}
