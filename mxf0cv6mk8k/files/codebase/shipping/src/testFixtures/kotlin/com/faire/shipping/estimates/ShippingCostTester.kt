package com.faire.shipping.estimates

import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.toTsv
import com.faire.core.machine_learning.xgboost.FakeXGBoostModelRunner
import com.faire.core.money.moneyOf
import com.faire.data.provider.DataProviderTester
import com.faire.inference.features.FakeOfflineFeatureStoreServiceClient
import com.faire.proto.currency.CurrencyUnit
import com.faire.proto.data.Features
import com.faire.proto.machine_learning.XGBoostModelConfig
import com.faire.search.ranking.features.FeatureIdentifierUtil
import com.faire.search.ranking.features.FeaturesBuilder
import com.faire.search.ranking.features.toFeatureIdentifier
import com.faire.search.ranking.features.toOfflineEnumFeaturesData
import com.faire.shipments.EasyPostPacking
import com.faire.shipments.ProductOptionModels
import com.faire.shipments.ShippingCostModelConfigurationsTester
import com.faire.shipments.VirtualPackerShippingCostModels
import com.faire.shipments.boosting.BrandTopShipFromAddressDataProvider
import com.faire.shipping.proto.ShippingProductOptionInfo
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
class ShippingCostTester @Inject internal constructor(
    private val xGBoostModelRunner: FakeXGBoostModelRunner,
    private val dataProviderTester: DataProviderTester,
    private val offlineFeatureStoreServiceClient: FakeOfflineFeatureStoreServiceClient,
    private val easyPostRatesFixtures: EasyPostRatesFixtures,
    private val shippingCostModelConfigurationsTester: ShippingCostModelConfigurationsTester,
) {
    fun setupShippingCosts(
        brandToken: Token<BRAND>,
        retailerCountries: List<Country>,
        brandCountry: Country = Country.USA,
    ) {
        setupShippingCosts(listOf(brandToken), retailerCountries, brandCountry)
    }

    fun setupShippingCosts(
        brandTokens: List<Token<BRAND>>,
        retailerCountries: List<Country>,
        brandsCountry: Country = Country.USA,
    ) {
        shippingCostModelConfigurationsTester.setupModelConfigurations()
        dataProviderTester.loadFromFileLines<BrandTopShipFromAddressDataProvider>(
            generateTsvForMultipleBrands(brandTokens, brandsCountry),
        )
        setupImputedBrandRetailerPctShippingCostOverGMVLtd(retailerCountries, brandsCountry)
    }

    private fun generateTsvForMultipleBrands(brandTokens: List<Token<BRAND>>, brandCountry: Country): String {
        val tsvBuilder = StringBuilder()

        for (brandToken in brandTokens) {
            tsvBuilder.append(
                """
            "${brandToken.id}","","${brandCountry.iso3166alpha3}","","","","",42.37608,-72.50949
                """.trimIndent(),
            ).append("\n")
        }
        return tsvBuilder.toString().toTsv()
    }

    private fun setupImputedBrandRetailerPctShippingCostOverGMVLtd(
        retailerCountries: List<Country>,
        brandCountry: Country,
    ) {
        insertFeatures(
            *retailerCountries.map { country ->
                FeaturesBuilder.buildFeatures(
                    FeatureIdentifierUtil.generateBrandCountryRetailerCountryCompositeIdentifier(
                        brandCountry,
                        country,
                    ).value,
                    FeatureIdentifierUtil.TYPE_BRAND_COUNTRY_RETAILER_COUNTRY,
                    mapOf(Pair("brand_country_retailer_country_pct_shipping_cost_over_gmv_ltd", 10.0)),
                    mapOf(),
                )
            }.toTypedArray(),
        )
    }

    fun predictValueForSpecificModel(modelName: String, predictedValue: Double?) {
        xGBoostModelRunner.specificValues[modelName] = predictedValue
    }

    fun addOnlineEasyPostModel(xgBoostModelConfig: XGBoostModelConfig) {
        shippingCostModelConfigurationsTester.addOnlineEasyPostModel(xgBoostModelConfig)
    }

    fun prepareForShippingCostEasyPostEstimation(
        retailer: EstimateRetailer,
        brand: EstimateBrand,
        products: List<ShippingProductOptionInfo>,
        predictedWeightValue: Double = 10.0,
        predictedVolumeValue: Double = 200.0,
        predictedParcelsValue: Double = 1.0,
        predictedShippingCostValue: Double = 1700.0,
        mockEasyPost: Boolean = true,
        easyPostMockCount: Int = 1,
    ) {
        setProductFeatures(products)
        for (packing in EASYPOST_PACKING_CONFIGS_TO_STUB) {
            predictValueForSpecificModel(packing.brandOrderModelSet.weightModel.modelFilenamePrefix, predictedWeightValue)
            predictValueForSpecificModel(packing.brandOrderModelSet.volumeModel.modelFilenamePrefix, predictedVolumeValue)
            predictValueForSpecificModel(packing.brandOrderModelSet.parcelsModel.modelFilenamePrefix, predictedParcelsValue)
        }
        predictValueForSpecificModel(VirtualPackerShippingCostModels.live.modelFilenamePrefix, predictedShippingCostValue)

        if (mockEasyPost) {
            val rates = listOf(
                easyPostRatesFixtures.createEasyPostRate(
                    carrier = "USPS",
                    service = "Priority",
                    rate = moneyOf(10_00L, CurrencyUnit.USD),
                    listRate = moneyOf(20_00L, CurrencyUnit.USD),
                    retailRate = moneyOf(30_00L, CurrencyUnit.USD),
                    deliveryDays = 1,
                ),
                easyPostRatesFixtures.createEasyPostRate(
                    carrier = "FedEx",
                    service = "Ground",
                    rate = moneyOf(1_00L, CurrencyUnit.USD),
                    listRate = moneyOf(2_00L, CurrencyUnit.USD),
                    retailRate = moneyOf(3_00L, CurrencyUnit.USD),
                    deliveryDays = 10,
                ),
            )
            repeat(easyPostMockCount) {
                easyPostRatesFixtures.mockSingleEasyPostResponse(
                    retailer = retailer,
                    brand = brand,
                    rates = rates,
                )
            }
        }
    }

    /**
     * Sets up v2- and v3-product-level features needed for BO model predictions
     */
    fun setProductFeatures(products: List<ShippingProductOptionInfo>) {
        deleteFeatureStoreData()
        for (product in products) {
            insertFeatures(
                productOptionFeatures(
                    product,
                    mapOf(
                        PRODUCT_OPTION_WEIGHT_MODEL_V2 to 7.0,
                        PRODUCT_OPTION_VOLUME_MODEL_V2 to 100.0,
                        PRODUCT_OPTION_WEIGHT_MODEL_V3 to 10.0,
                        PRODUCT_OPTION_VOLUME_MODEL_V3 to 125.0,
                    ),
                ),
            )
        }
    }

    fun productOptionFeatures(productOption: ShippingProductOptionInfo, features: Map<String, Double?>): Features {
        return FeaturesBuilder.buildFeatures(
            productOption.productOptionToken!!,
            FeatureIdentifierUtil.TYPE_PRODUCT_OPTION,
            features,
            mapOf(),
        )
    }

    fun brandFeatures(brandToken: Token<BRAND>, features: Map<String, Double?>): Features {
        return FeaturesBuilder.buildFeatures(brandToken.id, FeatureIdentifierUtil.TYPE_BRAND, features, mapOf())
    }

    fun insertFeatures(vararg features: Features) {
        offlineFeatureStoreServiceClient.putFeaturesAsEnumsForTest(
            features.associate { it.toFeatureIdentifier()!! to it.toOfflineEnumFeaturesData() },
        )
    }

    fun deleteFeatureStoreData() {
        offlineFeatureStoreServiceClient.deleteFeatureStoreData()
    }

    companion object {
        val EASYPOST_PACKING: EasyPostPacking = EasyPostPacking.V5
        val ASYNC_EASYPOST_PACKING: EasyPostPacking = EasyPostPacking.async
        val EASYPOST_PACKING_CONFIGS_TO_STUB: List<EasyPostPacking> =
            listOf(EASYPOST_PACKING, ASYNC_EASYPOST_PACKING).distinct()
        val MODEL_PREFIX = EASYPOST_PACKING.rateFeatureNamePrefix
        val ASYNC_MODEL_PREFIX = ASYNC_EASYPOST_PACKING.rateFeatureNamePrefix

        val PRODUCT_OPTION_WEIGHT_MODEL_V2 = ProductOptionModels.V2.itemWeightFeatureName
        val PRODUCT_OPTION_VOLUME_MODEL_V2 = ProductOptionModels.V2.itemVolumeFeatureName
        val PRODUCT_OPTION_WEIGHT_MODEL_V3 = ProductOptionModels.V3.itemWeightFeatureName
        val PRODUCT_OPTION_VOLUME_MODEL_V3 = ProductOptionModels.V3.itemVolumeFeatureName

        // Convenience aliases for the currently active model versions — update these when rolling out new models
        val ACTIVE_ORDER_WEIGHT_MODEL = EASYPOST_PACKING.brandOrderModelSet.weightModel.modelFilenamePrefix
        val ACTIVE_ORDER_VOLUME_MODEL = EASYPOST_PACKING.brandOrderModelSet.volumeModel.modelFilenamePrefix
        val ACTIVE_ORDER_PARCELS_MODEL = EASYPOST_PACKING.brandOrderModelSet.parcelsModel.modelFilenamePrefix
    }
}
