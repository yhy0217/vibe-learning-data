package com.faire.shipments.cost_prediction

import com.faire.address.Country
import com.faire.common.toTsv
import com.faire.core.machine_learning.xgboost.FakeXGBoostModelRunner
import com.faire.data.provider.DataProviderTester
import com.faire.inference.features.TestFeatureStore
import com.faire.search.ranking.features.FeatureIdentifierUtil
import com.faire.search.ranking.features.FeaturesBuilder
import com.faire.search.ranking.features.PrecomputedFeatures
import com.faire.search.ranking.features.toFeatureIdentifier
import com.faire.settings.types.ModelConfiguration.InferenceServiceMigrationStatus
import com.faire.shipments.ShippingCostModelConfigurationsTester
import com.faire.shipments.SimplifiedShippingCostModels
import com.faire.shipments.boosting.BrandTopShipFromAddressDataProvider
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat

internal class CartsShippingCostTester @Inject internal constructor(
    private val shippingCostModelConfigurationsTester: ShippingCostModelConfigurationsTester,
    private val xGBoostModelRunner: FakeXGBoostModelRunner,
    private val dataProviderTester: DataProviderTester,
    private val testFeatureStore: TestFeatureStore,
) {
    fun setupShippingCosts(
        brandTokens: List<String>,
        retailerCountries: List<Country>,
        brandsCountry: Country = Country.USA,
        inferenceServiceMigrationStatusForModels: Map<String, InferenceServiceMigrationStatus> = mapOf(),
    ) {
        shippingCostModelConfigurationsTester.setupModelConfigurations(
            inferenceServiceMigrationStatusForModels.withDefault { InferenceServiceMigrationStatus.NONE },
        )
        // Lat-long pair is needed for brand_top_shipping_dist_km rule
        dataProviderTester.loadFromFileLines<BrandTopShipFromAddressDataProvider>(
            generateTsvForMultipleBrands(
                brandTokens,
                brandsCountry,
            ),
        )
        // This is one of the ways to enable imputed_brand_retailer_pct_shipping_cost_over_gmv_ltd needed for the estimate
        setupImputedBrandRetailerPctShippingCostOverGMVLtd(retailerCountries, brandsCountry)
    }

    private fun generateTsvForMultipleBrands(brands: List<String>, brandCountry: Country = Country.USA): String {
        val tsvBuilder = StringBuilder()

        for (brandToken in brands) {
            tsvBuilder.append(
                """
            "$brandToken","","${brandCountry.iso3166alpha3}","","","","",42.37608,-72.50949
                """.trimIndent(),
            ).append("\n")
        }
        return tsvBuilder.toString().toTsv()
    }

    fun predictValueForSpecificModel(modelName: String, predictedValue: Double?) {
        xGBoostModelRunner.specificValues[modelName] = predictedValue
    }

    private fun setupImputedBrandRetailerPctShippingCostOverGMVLtd(
        retailerCountries: List<Country>,
        brandCountry: Country,
    ) {
        val features = getFeatures(retailerCountries, brandCountry)
        testFeatureStore.putFeaturesForTest(features.features)
    }

    private fun getFeatures(
        retailerCountries: List<Country>,
        brandCountry: Country,
    ): PrecomputedFeatures {
        val features = retailerCountries.map { country ->
            FeaturesBuilder.buildFeatures(
                FeatureIdentifierUtil.generateBrandCountryRetailerCountryCompositeIdentifier(
                    brandCountry,
                    country,
                ).value,
                FeatureIdentifierUtil.TYPE_BRAND_COUNTRY_RETAILER_COUNTRY,
                mapOf(Pair("brand_country_retailer_country_pct_shipping_cost_over_gmv_ltd", 10.0)),
                mapOf(),
            )
        }.toTypedArray()

        val featuresByIdentifier = features.map { it.toFeatureIdentifier()!! to it }.toMap()
        assertThat(features.size).isEqualTo(featuresByIdentifier.size)

        return PrecomputedFeatures(
            featuresByIdentifier,
        )
    }

    companion object {
        val nonModelFeatureRuleResults = listOf(
            "num_shipping_windows_in_cart",
            "num_brands_in_cart",
            "frontend_requested_switcher",
            "use_slow_easypost_prediction",
            "${SimplifiedShippingCostModels.live.modelFilenamePrefix}_predicted_usd_cents",
            "${SimplifiedShippingCostModels.live.modelFilenamePrefix}_lower_bound_usd_cents",
            "${SimplifiedShippingCostModels.live.modelFilenamePrefix}_upper_bound_usd_cents",
            "${SimplifiedShippingCostModels.live.modelFilenamePrefix}_shown_code",
            "${SimplifiedShippingCostModels.live.modelFilenamePrefix}_shown_usd_cents",
            "${SimplifiedShippingCostModels.live.modelFilenamePrefix}_shown_lower_bound_usd_cents",
            "${SimplifiedShippingCostModels.live.modelFilenamePrefix}_shown_upper_bound_usd_cents",
            "${SimplifiedShippingCostModels.live.modelFilenamePrefix}_shown_local_currency_cents",
            "${SimplifiedShippingCostModels.live.modelFilenamePrefix}_shown_lower_bound_local_currency_cents",
            "${SimplifiedShippingCostModels.live.modelFilenamePrefix}_shown_upper_bound_local_currency_cents",
            "shipping_cost_prediction_brand_capped",
            "shipping_cost_prediction",
            "production_simplified_predicted_usd_cents",
            "production_virtual_packer_predicted_usd_cents",
            "production_bo_weight_predicted_lb",
            "production_bo_volume_predicted_inch3",
            "production_bo_parcels_predicted",
        )
    }
}
