package com.faire.catalogs.bulk_products

import com.faire.catalogs.bulk_products.settings.BulkProductsMigratingSetting.BULK_PRODUCTS_CATALOGS_AS_SOURCE_OF_TRUTH_260304
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.env.ServiceName
import com.faire.settings.Settings
import com.faire.settings.SettingsMutator
import com.faire.settings.filterEnabledValues
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.jetbrains.annotations.VisibleForTesting

@Singleton
internal class RealBulkProductsServiceSourceChecker @Inject constructor(
    serviceName: ServiceName,
    private val settings: Settings,
    private val settingsMutator: SettingsMutator,
) : BulkProductsServiceSourceChecker {
    private val isCurrentlyInCatalogsService = serviceName.serviceName == CATALOGS_APP_NAME

    override fun isSourceForBrand(brandToken: Token<BRAND>): Boolean {
        return isCurrentlyInCatalogsService ==
            settings.get(brandToken, BULK_PRODUCTS_CATALOGS_AS_SOURCE_OF_TRUTH_260304)
    }

    override fun requireSourceOfTruthForBrand(brandToken: Token<BRAND>) {
        require(isSourceForBrand(brandToken)) {
            "The current service is not the source of truth for $brandToken. Forbidding write"
        }
    }

    override fun overrideSourceOfTruthForBrandToCatalogs(brandToken: Token<BRAND>) {
        settingsMutator.override(
            identifier = brandToken,
            setting = BULK_PRODUCTS_CATALOGS_AS_SOURCE_OF_TRUTH_260304,
            overrideBucketName = OVERRIDE_ENABLED_SEGMENT,
        )
    }

    override fun <V : Any> filterEnabledValuesInSourceService(
        values: Collection<V>,
        nullableIdentifierSelector: V.() -> Token<BRAND>?,
    ): Sequence<V> {
        return settings.filterEnabledValuesInSourceService(values, nullableIdentifierSelector)
    }

    private inline fun <V : Any> Settings.filterEnabledValuesInSourceService(
        values: Collection<V>,
        crossinline nullableIdentifierSelector: V.() -> Token<BRAND>?,
    ): Sequence<V> {
        val valuesWithCatalogsSoT = this.filterEnabledValues(
            setting = BULK_PRODUCTS_CATALOGS_AS_SOURCE_OF_TRUTH_260304,
            values = values,
            nullableIdentifierSelector = nullableIdentifierSelector,
        )

        return if (isCurrentlyInCatalogsService) {
            valuesWithCatalogsSoT
        } else {
            values.asSequence() - valuesWithCatalogsSoT.toSet()
        }
    }

    internal companion object {
        @VisibleForTesting
        internal const val CATALOGS_APP_NAME = "catalogs"

        @VisibleForTesting
        internal const val OVERRIDE_ENABLED_SEGMENT = "override-enabled"
    }
}
