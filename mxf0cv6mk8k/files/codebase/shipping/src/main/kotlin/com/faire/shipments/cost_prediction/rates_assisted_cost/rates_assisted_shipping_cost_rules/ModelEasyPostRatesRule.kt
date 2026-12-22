package com.faire.shipments.cost_prediction.rates_assisted_cost.rates_assisted_shipping_cost_rules

import com.faire.common.toToken
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.MigratingEntityRouter
import com.faire.proto.admin.RuleResult
import com.faire.proto.data.Address
import com.faire.proto.data.ShippingApiVendor
import com.faire.proto.measurements.Dimension
import com.faire.proto.measurements.DistanceUnit
import com.faire.proto.measurements.MassUnit
import com.faire.proto.measurements.Weight
import com.faire.proto.shipping.Parcel
import com.faire.risk.common.RuleResults
import com.faire.search.ranking.features.FeatureIdentifierUtil
import com.faire.shipments.EasyPostPacking
import com.faire.shipments.ProductOptionModel
import com.faire.shipments.addresses.ShippingAddressService
import com.faire.shipments.addresses.data.ValidatedAddresses
import com.faire.shipments.addresses.data.toExpandedAddress
import com.faire.shipments.cost_prediction.rates_assisted_cost.RatesAssistedShippingCostPredictionRule
import com.faire.shipments.cost_prediction.rates_assisted_cost.RatesAssistedShippingCostPredictionRuleParameter
import com.faire.shipments.cost_prediction.rates_assisted_cost.rates_assisted_shipping_cost_rules.metrics.ShipmentServiceCallDurationMetric
import com.faire.shipments.rates.GetSwfRatesForReportingRequest
import com.faire.shipments.service.ShipmentService
import com.faire.shipments.ship_with_faire.ShipWithFaireService
import com.faire.shipping.migrations.infra.MainShippingDbMigrationConfiguration
import kotlin.math.cbrt
import kotlin.math.roundToInt

// Guardrails defined for model calls
private const val MIN_ACCEPTABLE_WEIGHT_PREDICTION_LB = 0.25
private const val MIN_ACCEPTABLE_VOLUME_PREDICTION_CUBIC_INCHES = 144.0 // 144/1728 = 0.0833 < 0.1 cubic feet
private const val MAX_ACCEPTABLE_PARCEL_WEIGHT_LB = 149.99
private const val MIN_ACCEPTABLE_NUMBER_OF_PARCELS = 1 // we cannot have 0 or negative parcels
private val logger = Logger.getLogger(ProductArea.SHIPPING)

/**
 * Results from evaluating an EasyPost packing
 */
internal data class ModelEvaluationResult(
    val weightPredictionLb: Double?,
    val volumePredictionCubicInches: Double?,
    val numberOfParcels: Int?,
    val weightPerParcelLb: Double?,
    val dimensionPerParcelInches: Double?,
)

internal abstract class ModelEasyPostRatesRule(
    private val shipmentService: ShipmentService,
    private val shippingAddressService: ShippingAddressService,
    private val shipWithFaireService: ShipWithFaireService,
    private val shippingRatesToRulesMapper: ShippingRatesToRulesMapper,
    private val migratingEntityRouter: MigratingEntityRouter,
) : RatesAssistedShippingCostPredictionRule() {

    /**
     * Returns the EasyPost packings to evaluate
     */
    protected abstract fun getPackings(
        parameter: RatesAssistedShippingCostPredictionRuleParameter,
    ): List<EasyPostPacking>

    override fun evaluate(parameter: RatesAssistedShippingCostPredictionRuleParameter): List<RuleResult> {
        val results = mutableListOf<RuleResult>()

        val destination = parameter.destination
        if (destination == null) {
            results.add(destinationIsMissing)
            return results
        }

        val origin = parameter.origin
        if (origin == null) {
            results.add(originIsMissing)
            return results
        }

        val packings = getPackings(parameter)

        // Evaluate each packing
        for (packing in packings) {
            // Check if product-level features are available for this packing
            val productOptionModel = packing.brandOrderModelSet.productOptionModel
            val isWeightPredictionMissing = parameter.baseShippingCostRuleResults.firstOrNull {
                it.featureName == productOptionModel.weightSumFeatureName
            }?.featureValue == null
            val isVolumePredictionMissing = parameter.baseShippingCostRuleResults.firstOrNull {
                it.featureName == productOptionModel.volumeSumFeatureName
            }?.featureValue == null

            if (isWeightPredictionMissing || isVolumePredictionMissing) {
                val productOptionFeatureStats = getProductOptionFeatureStats(parameter, productOptionModel)
                results.add(
                    result(
                        productOptionModel.diagnosticFeatureName("pct_items_with_missing_product_weight"),
                        productOptionFeatureStats.missingWeightPercentage,
                    ),
                )
                results.add(
                    result(
                        productOptionModel.diagnosticFeatureName("pct_items_with_missing_product_volume"),
                        productOptionFeatureStats.missingVolumePercentage,
                    ),
                )

                if (isWeightPredictionMissing) {
                    results.add(productWeightPredictionMissing(productOptionModel))
                }
                if (isVolumePredictionMissing) {
                    results.add(productVolumePredictionMissing(productOptionModel))
                }
                continue
            }

            // Evaluate the model and get predictions
            val evaluationResult = evaluatePacking(parameter, packing, results)

            // Generate parcels from the evaluation result
            val parcels = getWeightAndVolumeParcels(
                numberOfParcels = evaluationResult.numberOfParcels,
                weightPerParcelLb = evaluationResult.weightPerParcelLb,
                dimensionPerParcelInches = evaluationResult.dimensionPerParcelInches,
            )

            if (parcels.isEmpty()) {
                results.add(parcelsAreEmpty(packing))
                continue
            }

            // Call EasyPost with the generated parcels
            val carriers = shipWithFaireService.getApplicableCarrierAccounts(
                apiVendor = ShippingApiVendor.EASYPOST,
                fromAddressToken = origin.token?.toToken(),
                fromCountry = origin.iso3CountryCode!!,
                toCountry = destination.iso3CountryCode!!,
                parcels = parcels,
            )
            if (carriers.isEmpty()) {
                results.add(noEasyPostCarriersConfigured)
                continue
            }

            val prefix = packing.version
            val typeOfInference = "virtual_packer_$prefix"

            try {
                val easyPostResponse = migratingEntityRouter.withDatabaseRouting(
                    MainShippingDbMigrationConfiguration,
                    parameter.brandToken,
                ) {
                    val validatedAddresses = buildValidatedAddresses(parameter, origin, destination)
                    ShipmentServiceCallDurationMetric.trackExecutionTime(
                        listOf(
                            ShipmentServiceCallDurationMetric.Labels.INFERENCE_TYPE withValue typeOfInference,
                        ),
                    ) {
                        shipmentService.getShipWithFaireShippingRateEstimatesForCheckout(
                            GetSwfRatesForReportingRequest(
                                brandToken = parameter.brandToken,
                                parcels = parcels,
                                validatedAddresses = validatedAddresses,
                                retailerToken = parameter.retailerToken,
                                shouldFilter = false,
                                brandCurrency = parameter.brandCurrency,
                                isInternal = parameter.isInternal,
                            ),
                        )
                    }
                }
                if (easyPostResponse.rates.isEmpty()) {
                    results.add(easyPostRatesAreEmpty)
                    continue
                }

                shippingRatesToRulesMapper.addRuleResultsForSingleResponseSet(
                    easyPostResponse.rates,
                    parameter,
                    results,
                    "${prefix}_",
                )
            } catch (e: Exception) {
                logger.warn(
                    throwable = e,
                    message = "Error fetching shipping rates at checkout estimates for cart",
                    metadata = CustomLogDetails.metadata(
                        "parentToken" to parameter.parentToken,
                        "brandAndShippingWindowToken" to parameter.token,
                        "inference" to typeOfInference,
                        "parcels" to parcels.toString(),
                    ),
                )
                results.add(easyPostFailed)
            }
        }
        return results
    }

    /**
     * Evaluates a packing and returns the predictions with guardrails applied.
     * Also adds intermediate results to the results list for observability.
     */
    private fun evaluatePacking(
        parameter: RatesAssistedShippingCostPredictionRuleParameter,
        packing: EasyPostPacking,
        results: MutableList<RuleResult>,
    ): ModelEvaluationResult {
        // Extract brand-order model predictions
        val brandOrderModelSet = packing.brandOrderModelSet
        val weightPredictionLb = parameter.baseShippingCostRuleResults
            .firstOrNull { it.featureName == brandOrderModelSet.weightModel.modelFilenamePrefix }?.featureValue?.let {
                maxOf(it, MIN_ACCEPTABLE_WEIGHT_PREDICTION_LB)
            }
        val volumePredictionCubicInches = parameter.baseShippingCostRuleResults
            .firstOrNull { it.featureName == brandOrderModelSet.volumeModel.modelFilenamePrefix }?.featureValue?.let {
                maxOf(it, MIN_ACCEPTABLE_VOLUME_PREDICTION_CUBIC_INCHES)
            }
        val numberOfParcels = parameter.baseShippingCostRuleResults
            .firstOrNull { it.featureName == brandOrderModelSet.parcelsModel.modelFilenamePrefix }?.featureValue?.let {
                maxOf(it.roundToInt(), MIN_ACCEPTABLE_NUMBER_OF_PARCELS)
            }

        // Calculate per-parcel metrics
        val weightPerParcelLb = if (numberOfParcels != null && weightPredictionLb != null) {
            minOf(weightPredictionLb / numberOfParcels, MAX_ACCEPTABLE_PARCEL_WEIGHT_LB)
        } else {
            null
        }
        val dimensionPerParcelInches = if (numberOfParcels != null && volumePredictionCubicInches != null) {
            cbrt(volumePredictionCubicInches / numberOfParcels)
        } else {
            null
        }

        // Add intermediate results for observability
        results.add(result(packing.diagnosticFeatureName("weight_prediction_lb"), weightPredictionLb))
        results.add(result(packing.diagnosticFeatureName("weight_per_parcel_lb"), weightPerParcelLb))
        results.add(
            result(packing.diagnosticFeatureName("volume_prediction_cubic_inches"), volumePredictionCubicInches),
        )
        results.add(result(packing.diagnosticFeatureName("dimension_per_parcel_inches"), dimensionPerParcelInches))
        results.add(result(packing.diagnosticFeatureName("parcel_prediction"), numberOfParcels))
        results.add(result(packing.diagnosticFeatureName("number_of_parcels"), numberOfParcels))

        return ModelEvaluationResult(
            weightPredictionLb = weightPredictionLb,
            volumePredictionCubicInches = volumePredictionCubicInches,
            numberOfParcels = numberOfParcels,
            weightPerParcelLb = weightPerParcelLb,
            dimensionPerParcelInches = dimensionPerParcelInches,
        )
    }

    private fun buildValidatedAddresses(
        parameter: RatesAssistedShippingCostPredictionRuleParameter,
        origin: Address,
        destination: Address,
    ): ValidatedAddresses {
        val brandContactInfo = parameter.brandContactInfo
        val retailerContactInfo = parameter.retailerContactInfo
        if (brandContactInfo == null || retailerContactInfo == null) {
            return shippingAddressService.getValidatedAddresses(
                brandToken = parameter.brandToken,
                retailerToken = parameter.retailerToken,
                senderAddress = origin,
                recipientAddress = destination,
            )
        }
        return ValidatedAddresses(
            fromAddress = brandContactInfo.toExpandedAddress(origin),
            toAddress = retailerContactInfo.toExpandedAddress(destination),
        )
    }

    protected fun getWeightAndVolumeParcels(
        numberOfParcels: Int?,
        weightPerParcelLb: Double?,
        dimensionPerParcelInches: Double?,
    ): List<Parcel> {
        return if (
            numberOfParcels == null ||
            weightPerParcelLb == null ||
            dimensionPerParcelInches == null
        ) {
            listOf()
        } else {
            generateSequence {
                Parcel(
                    dimension = Dimension(
                        length = dimensionPerParcelInches,
                        width = dimensionPerParcelInches,
                        height = dimensionPerParcelInches,
                        unit = DistanceUnit.INCHES,
                    ),
                    weight = Weight(weightPerParcelLb, MassUnit.POUNDS),
                )
            }.take(numberOfParcels).toList()
        }
    }

    private fun getProductOptionFeatureStats(
        parameter: RatesAssistedShippingCostPredictionRuleParameter,
        productOptionModel: ProductOptionModel,
    ): ProductOptionFeatureStats {
        val productOptions = parameter.productOptionShippingInfoList.orEmpty()
        val total = productOptions.size

        if (total == 0) return ProductOptionFeatureStats(missingWeightPercentage = 0.0, missingVolumePercentage = 0.0)

        var missingWeight = 0
        var missingVolume = 0

        for (info in productOptions) {
            val features = parameter.productOptionFeatures
                ?.get(FeatureIdentifierUtil.generateIdentifier(info.productOptionToken))
                ?.features
            if (features == null) {
                missingWeight++
                missingVolume++
            } else {
                if (features[productOptionModel.itemWeightFeatureName]?.value_ == null) missingWeight++
                if (features[productOptionModel.itemVolumeFeatureName]?.value_ == null) missingVolume++
            }
        }

        return ProductOptionFeatureStats(
            missingWeightPercentage = missingWeight.toDouble() / total,
            missingVolumePercentage = missingVolume.toDouble() / total,
        )
    }

    private data class ProductOptionFeatureStats(
        val missingWeightPercentage: Double,
        val missingVolumePercentage: Double,
    )

    companion object {
        val easyPostFailed = RuleResults.resultWithDecision(
            featureName = "easy_post_call_failed",
            value = true,
            decision = RuleResult.Decision.FAIL,
        )
        fun parcelsAreEmpty(packing: EasyPostPacking): RuleResult = RuleResults.resultWithDecision(
            featureName = packing.diagnosticFeatureName("parcels_are_empty"),
            value = true,
            decision = RuleResult.Decision.FAIL,
        )
        val originIsMissing = RuleResults.resultWithDecision(
            featureName = "origin_is_missing",
            value = true,
            decision = RuleResult.Decision.FAIL,
        )
        val destinationIsMissing = RuleResults.resultWithDecision(
            featureName = "destination_is_missing",
            value = true,
            decision = RuleResult.Decision.FAIL,
        )
        val noEasyPostCarriersConfigured = RuleResults.resultWithDecision(
            featureName = "easypost_carriers_are_missing",
            value = true,
            decision = RuleResult.Decision.FAIL,
        )
        val easyPostRatesAreEmpty = RuleResults.resultWithDecision(
            featureName = "easypost_rates_are_empty",
            value = true,
            decision = RuleResult.Decision.FAIL,
        )
        fun productWeightPredictionMissing(productOptionModel: ProductOptionModel): RuleResult = RuleResults.resultWithDecision(
            featureName = productOptionModel.diagnosticFeatureName("product_weight_prediction_missing"),
            value = true,
            decision = RuleResult.Decision.FAIL,
        )
        fun productVolumePredictionMissing(productOptionModel: ProductOptionModel): RuleResult = RuleResults.resultWithDecision(
            featureName = productOptionModel.diagnosticFeatureName("product_volume_prediction_missing"),
            value = true,
            decision = RuleResult.Decision.FAIL,
        )

        val failedRulesSet = setOf(
            easyPostFailed,
            noEasyPostCarriersConfigured,
            easyPostRatesAreEmpty,
            originIsMissing,
            destinationIsMissing,
        ) + EasyPostPacking.all.map { parcelsAreEmpty(it) } +
            EasyPostPacking.productOptionModels.flatMap {
                listOf(productWeightPredictionMissing(it), productVolumePredictionMissing(it))
            }
    }
}
