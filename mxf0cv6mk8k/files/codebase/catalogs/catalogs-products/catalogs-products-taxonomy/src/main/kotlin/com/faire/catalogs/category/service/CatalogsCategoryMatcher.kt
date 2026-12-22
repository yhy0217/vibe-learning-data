package com.faire.catalogs.category.service

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.settings.Settings
import com.faire.settings.definitions.TypedFeatureSetting
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Re-implemented CategoryMatcher to avoid dependencies on category tree code.
 */
@TagProductArea(ProductArea.TAXONOMY)
@Singleton
internal class CatalogsCategoryMatcher @Inject constructor(
    private val settings: Settings,
) {
    fun pathIdentifierMatchedCategorySettings(
        pathIdentifiers: Collection<String>,
        pathIdentifierSettings: List<TypedFeatureSetting<List<String>, Unit>>,
    ): List<TypedFeatureSetting<List<String>, Unit>> {
        return pathIdentifierSettings.filter { setting ->
            val settingPathIdentifiers = settings.get(setting)
            settingPathIdentifiers.any { settingPath ->
                pathIdentifiers.any { it == settingPath }
            }
        }
    }
}
