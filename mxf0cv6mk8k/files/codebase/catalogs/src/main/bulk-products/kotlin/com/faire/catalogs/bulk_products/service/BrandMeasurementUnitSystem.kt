package com.faire.catalogs.bulk_products.service

import com.faire.address.Country
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScopedProvider

/**
 * Class to classify the measurement unit system used for a brand
 */
internal enum class BrandMeasurementUnitSystem {
    IMPERIAL,
    METRIC,
    ;

    companion object {
        /**
         * For the purposes of bulk upload and onboarding linesheet, we treat every country except
         * USA and Canada as having a metric measurement unit system
         */
        fun ofCountry(country: Country?): BrandMeasurementUnitSystem {
            return if (country == Country.USA || country == Country.CAN) {
                IMPERIAL
            } else {
                METRIC
            }
        }
    }

    internal data class CurrentBrandMeasurementUnitSystem(
        var brandMeasurementUnitSystem: BrandMeasurementUnitSystem? = null,
    )
}

/**
 * Action scope that can be used to cache the current brand's measurement unit system in use within a single thread
 *
 * When a brand's measurement unit system changes, the cache should be manually updated so that the cache is not stale
 */
@Singleton
internal class ActionScopedCurrentBrandMeasurementUnitSystemProvider @Inject constructor() :
    ActionScopedProvider<BrandMeasurementUnitSystem.CurrentBrandMeasurementUnitSystem> {
    override fun get(): BrandMeasurementUnitSystem.CurrentBrandMeasurementUnitSystem {
        return BrandMeasurementUnitSystem.CurrentBrandMeasurementUnitSystem()
    }
}
