package com.faire.catalogs.bulk_products.attributes.service

import com.faire.catalogs.bulk_products.BulkProductsMigratingSharedSetting
import com.faire.catalogs.bulk_products.ProductColumnIdentifier
import com.faire.common.Token
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class AttributeColumnIdentifierToAttributeTokenLookupProvider @Inject constructor(
    private val settings: Settings,
) {
    fun getMapping(): Map<ProductColumnIdentifier, Token<TAXONOMY_ATTRIBUTE>> {
        val rawLookup = settings.get(
            BulkProductsMigratingSharedSetting.ATTRIBUTE_COLUMN_IDENTIFIER_TO_ATTRIBUTE_TOKEN_V2,
        )

        return rawLookup.mapNotNull { (columnIdentifier, taxonomyAttribute) ->
            val identifier = ProductColumnIdentifier.from(columnIdentifier) ?: return@mapNotNull null
            identifier to taxonomyAttribute
        }.toMap()
    }
}
