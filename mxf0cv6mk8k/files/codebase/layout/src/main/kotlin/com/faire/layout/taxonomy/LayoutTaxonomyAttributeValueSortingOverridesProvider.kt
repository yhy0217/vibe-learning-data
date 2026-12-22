package com.faire.layout.taxonomy

import com.faire.core.session.SessionDataProvider
import com.faire.settings.Settings
import com.faire.settings.definitions.get
import com.faire.taxonomy.TaxonomyAttributeValueSortingOverridesProvider
import com.faire.taxonomy.TaxonomyCoreSettings.ATTRIBUTE_VALUE_SORTING_OVERRIDES
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class LayoutTaxonomyAttributeValueSortingOverridesProvider @Inject constructor(
    private val sessionDataProvider: SessionDataProvider,
    private val settings: Settings,
) : TaxonomyAttributeValueSortingOverridesProvider {
    override fun getAttributeValueSortingOverrides(): Map<String, String> {
        val sessionData = sessionDataProvider.get()
        return sessionData?.let { settings.get(it, ATTRIBUTE_VALUE_SORTING_OVERRIDES) } ?: mapOf()
    }
}
