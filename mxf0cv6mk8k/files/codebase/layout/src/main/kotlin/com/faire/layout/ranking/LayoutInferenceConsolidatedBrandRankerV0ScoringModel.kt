package com.faire.layout.ranking

import com.faire.address.Continent
import com.faire.address.Country
import com.faire.address.GlobalPostalCodes
import com.faire.address.GlobalPostalCodes.CountryAndPostalCode
import com.faire.address.LegacyStateOrProvince
import com.faire.address.PostalCodeNormalizer
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.filterNotNullValues
import com.faire.common.mapToSet
import com.faire.core.http.safeExecute
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.machine_learning.xgboost.XGBoostModel.ProductRankingModelConfig.SAGEMAKER_CONSOLIDATED_BRAND_RANKER_0
import com.faire.core.session.RequestInformation
import com.faire.core.time.Clock
import com.faire.geoip.GeoIpProvider
import com.faire.inference.generated.callers.ConsolidatedBrandRankerV0Caller
import com.faire.proto.data.Brand.PrimaryCategory
import com.faire.proto.inference.pipeline.services.InferencePipelineServiceClient
import com.faire.proto.inference.pipeline.types.InferencePipelineResponse
import com.faire.ranking.RankingBrand
import com.faire.ranking.RankingSessionData.BestAddress
import com.faire.search.ranking.features.FeatureIdentifierUtil
import com.faire.search.ranking.features.context.CurrentBrandContext
import com.faire.search.ranking.model.candidatescore.CandidateScore
import com.faire.search.ranking.model.candidatescore.ModelCandidateScore
import com.faire.search.ranking.systems.brandbased.common.BrandBasedFeaturesContext
import com.faire.search.ranking.systems.brandbased.common.BrandRankingContext
import com.faire.search.ranking.systems.brandbased.common.userinteraction.BrandBasedUserInteractionFeaturesContext
import com.faire.shipments.boosting.BrandShippingPostalInformation
import com.faire.shipments.boosting.BrandShippingPostalInformationDataProvider
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.jetbrains.annotations.VisibleForTesting
import org.joda.time.DateTime

class LayoutInferenceConsolidatedBrandRankerV0ScoringModel<FEATURES_CONTEXT, USER_INTERACTION_CONTEXT>(
    private val context: BrandRankingContext<FEATURES_CONTEXT, USER_INTERACTION_CONTEXT>,
    private val inferencePipelineServiceClient: InferencePipelineServiceClient,
    private val clock: Clock,
    private val promotedType: String,
    private val geoIpProvider: GeoIpProvider,
    private val brandShippingCostPostalInformationDataProvider: BrandShippingPostalInformationDataProvider,
    private val requestInformationProvider: ActionScopedOptional<RequestInformation>,
    private val globalPostalCodes: GlobalPostalCodes,
    private val dataLoader: DataLoader,
) : LayoutInferenceCandidateScoringModel<RankingBrand>()
    where FEATURES_CONTEXT : BrandBasedFeaturesContext,
          USER_INTERACTION_CONTEXT : BrandBasedUserInteractionFeaturesContext {

    override fun getName(): String {
        val modelFilenamePrefix = SAGEMAKER_CONSOLIDATED_BRAND_RANKER_0.modelConfig.modelFilenamePrefix!!
        return "$modelFilenamePrefix:$modelFilenamePrefix"
    }

    override fun scoreCandidates(candidates: List<RankingBrand>): List<ModelCandidateScore> {
        val searchBrands = dataLoader.getConsolidatedBrandRankerBrands(candidates.mapToSet { it.token })
        val currentBrand = (context.getFeaturesContext() as? CurrentBrandContext)?.currentBrand

        val retailerIpAddressLatLong = requestInformationProvider.getIfInScope()?.ipAddress?.let {
            geoIpProvider.getLatLongFromIpAddress(it)
        }
        val brandTokensToPostalInformation = brandShippingCostPostalInformationDataProvider.get(searchBrands.keys)

        val brandTokenToCountryAndPostalCode = searchBrands.mapValues { (_, brand) ->
            getGlobalBrandCountryAndPostalCodes(
                brand,
                brandTokensToPostalInformation,
            )
        }

        val retailerGlobalCountryAndPostalCode = getGlobalRetailerCountryAndPostalCodes(
            rankingSessionData.bestAddress,
        )

        val globalCountryAndPostalCodes = brandTokenToCountryAndPostalCode.values.filterNotNull() +
            listOfNotNull(retailerGlobalCountryAndPostalCode)

        val countryAndPostalCodeToCoordinatesMap = globalPostalCodes.batchGetLatLong(globalCountryAndPostalCodes)

        val retailerCoordinates = countryAndPostalCodeToCoordinatesMap[retailerGlobalCountryAndPostalCode]
            ?: rankingSessionData.bestAddress?.latLong

        val brandToCoordinatesLookup = brandTokenToCountryAndPostalCode
            .mapValues { (_, countryAndPostalCode) ->
                countryAndPostalCodeToCoordinatesMap[countryAndPostalCode]
            }
            .filterNotNullValues()

        val request = ConsolidatedBrandRankerV0Caller.createRequest(
            items = candidates.map { candidateBrand ->
                val brand = searchBrands[candidateBrand.token]

                ConsolidatedBrandRankerV0Caller.RequestItem(
                    brand_token = brand?.token?.id,
                    is_new_brand = brand?.isNew(clock.currentDateTime()),
                    brand_latitude = brandToCoordinatesLookup[brand?.token]?.latitude,
                    brand_longitude = brandToCoordinatesLookup[brand?.token]?.longitude,
                    brand_minimum_order_cents = brand?.firstOrderMinimumAmountCents?.toDouble(),
                    candidate_brand_token = brand?.token?.id,
                )
            },
            request_id = requestId,
            is_retailer_logged_out = rankingSessionData.retailerToken == null,
            promoted_type = promotedType,
            retailer_continent = retailerContinent,
            retailer_country = retailerCountry,
            retailer_token = rankingSessionData.retailerToken?.id,
            retailer_tradezone = retailerTradezone,
            store_type = retailerStoreType,
            current_brand_token = currentBrand?.token?.id,
            last_query = context.getUserInteractionFeaturesContext().queryProcessResults?.getNormalizedQueryText(),
            retailer_latitude = retailerCoordinates?.latitude,
            retailer_latitude_ip = retailerIpAddressLatLong?.latitude,
            retailer_longitude = retailerCoordinates?.longitude,
            retailer_longitude_ip = retailerIpAddressLatLong?.longitude,
            retailer_state = retailerState,
            source_brand_token = currentBrand?.token?.id,
            identifier_type = null,
            source = null,
        )

        val response = inferencePipelineServiceClient.ConsolidatedBrandRankerV0().safeExecute(request) { _, _ ->
            InferencePipelineResponse()
        }

        val responseItemsByBrandToken = ConsolidatedBrandRankerV0Caller.unpackResponse(response)
            .associateBy { it.brand_token }

        return candidates.map { candidate ->
            val responseItem = responseItemsByBrandToken.getValue(candidate.token)
            val predictionScore = ModelCandidateScore(
                CandidateScore.Score.Known(responseItem.prediction_score),
                "${getName()}.prediction",
            )
            val calibratedScore = responseItem.calibrated_score?.let { score ->
                ModelCandidateScore(
                    CandidateScore.Score.Known(score),
                    "${getName()}.calibrated",
                    listOf(predictionScore),
                )
            }

            calibratedScore ?: predictionScore
        }
    }

    override fun getFinalModelFeatures(enableDsl: Boolean): Set<String> {
        return finalModelFeatures
    }

    // All of these fields are dependent on the context and not the candidates so we only have to compute them once
    private val rankingSessionData = context.getFeaturesContext().rankingSessionData
    private val requestId = checkNotNull(context.requestId) { "Must have non-null request ID to call Inference" }
    private val retailerCountry = rankingSessionData.country
    private val retailerContinent = Continent.getContinentFromCountry(retailerCountry)
    private val retailerTradezone = FeatureIdentifierUtil.generateTradezone(retailerCountry)
    private val retailerState = rankingSessionData.bestAddress?.state
    private val retailerStoreType = rankingSessionData.retailerStyleQuizStoreType

    private fun getGlobalBrandCountryAndPostalCodes(
        brand: DataLoader.ConsolidatedBrandRankerBrands,
        brandToPostcodeMap: Map<Token<BRAND>, BrandShippingPostalInformation>,
    ): CountryAndPostalCode? {
        val brandCountry = brand.country ?: brand.state?.country() ?: return null
        val brandPostalCode = brandToPostcodeMap[brand.token]?.brandPostalCode ?: return null
        val parsedBrandPostalCodes = PostalCodeNormalizer.normalizePostalCode(
            country = brandCountry,
            postalCode = brandPostalCode,
            shorten = true,
        )
        return CountryAndPostalCode(brandCountry, parsedBrandPostalCodes)
    }

    private fun getGlobalRetailerCountryAndPostalCodes(
        retailerAddress: BestAddress?,
    ): CountryAndPostalCode? {
        val retailerCountry = retailerAddress?.country ?: retailerAddress?.state?.country() ?: return null
        val retailerPostalCode = retailerAddress?.postalCode ?: return null
        val parsedRetailerPostalCodes = PostalCodeNormalizer.normalizePostalCode(
            country = retailerCountry,
            postalCode = retailerPostalCode,
            shorten = true,
        )
        return CountryAndPostalCode(retailerCountry, parsedRetailerPostalCodes)
    }

    interface DataLoader {
        fun getConsolidatedBrandRankerBrands(
            tokens: Set<Token<BRAND>>,
        ): Map<Token<BRAND>, ConsolidatedBrandRankerBrands>

        data class ConsolidatedBrandRankerBrands(
            val token: Token<BRAND>,
            val name: String,
            val basedInCountry: String?,
            val basedInState: String?,
            val firstActiveAt: Long?,
            val firstOrderMinimumAmountCents: Long?,
            val primaryCategory: PrimaryCategory?,
        ) {
            val country: Country?
                get() = basedInCountry?.let { Country.from(it) }

            val state: LegacyStateOrProvince?
                get() = basedInState?.let { LegacyStateOrProvince.from(it) }

            fun isNew(now: DateTime): Boolean {
                return firstActiveAt != null && DateTime(firstActiveAt).isAfter(now.minusDays(30))
            }
        }
    }

    companion object {
        // This is static and just copy/pasted from the manifest.
        @Suppress("MaxLineLength")
        @VisibleForTesting
        val finalModelFeatures = setOf(
            "brand_age_on_faire_days",
            "brand_avg_delivery_days_all_time",
            "brand_avg_fulfillment_days_all_time",
            "brand_avg_hero_image_resolution",
            "brand_avg_images_per_product",
            "brand_avg_pricepoint",
            "brand_avg_pricepoint_new_arrivals",
            "brand_avg_review_ratings",
            "brand_avg_review_ratings_posterior",
            "brand_brand_brand_brand_pmi_0",
            "brand_brand_brand_brand_pmi_05",
            "brand_cancellation_dollars_per_order",
            "brand_capped_net_faire_shipping_cost_fraction_6months",
            "brand_cart_seg_diff_percent_value_30d",
            "brand_checkout_rate_distinct_retailers_12w_v5",
            "brand_click_to_cart_rate_12w",
            "brand_click_to_cart_rate_4w",
            "brand_click_to_cart_rate_distinct_retailers_12w_v5",
            "brand_cm_per_order",
            "brand_commission_rate_ltd",
            "brand_count_ordering_retailers_all_time",
            "brand_country_retailer_country_pct_shipping_cost_over_gmv_ltd",
            "brand_ctr_seg_diff_percent_value_30d",
            "brand_damaged_missing_rate_12w",
            "brand_days_since_last_order_brand_contacted",
            "brand_delay_rate_12w",
            "brand_first_order_minimum_amount_cents",
            "brand_freight_dollars_covered_per_order",
            "brand_impression_to_cart_1h_rate_percent_value_new_arrivals",
            "brand_impression_to_click_rate_12w",
            "brand_impression_to_click_rate_4w",
            "brand_impression_to_click_rate_distinct_retailer_recency_95_v5",
            "brand_impression_to_click_rate_percent_value_new_arrivals",
            "brand_insider_fraction_brand_orders_3m",
            "brand_insider_fraction_brand_orders_ltd",
            "brand_insider_fraction_brand_orders_returned_ltd",
            "brand_insider_fraction_cured_returned_gmv",
            "brand_insider_fraction_gmv_3m",
            "brand_insider_fraction_gmv_ltd",
            "brand_insider_gmv_3m",
            "brand_maker_paid_shipping_fraction_lifetime",
            "brand_mean_brand_order_volume_8w",
            "brand_mean_brand_proportion_shipping_cost_8w",
            "brand_minimum_order_cents",
            "brand_net_faire_shipping_cost_fraction_lifetime",
            "brand_num_board_adds_12w_v5_log",
            "brand_num_brand_orders_3m",
            "brand_num_brand_orders_ltd",
            "brand_num_brand_orders_returned_ltd",
            "brand_num_cart_adds_12w",
            "brand_num_cart_adds_4w",
            "brand_num_cart_adds_distinct_retailers_12w_v5_log",
            "brand_num_checkouts_12w_v5_log",
            "brand_num_click_distinct_retailers_recency_90_v5_log",
            "brand_num_clicks_12w",
            "brand_num_clicks_1w",
            "brand_num_clicks_4w",
            "brand_num_faire_retailers",
            "brand_num_impressions_4w",
            "brand_num_impressions_distinct_retailers_12w_v5_log",
            "brand_num_independent_kg_retailers",
            "brand_num_insider_brand_orders_3m",
            "brand_num_retailers_submitting_ratings",
            "brand_number_of_products",
            "brand_number_of_stockists",
            "brand_prior_impression_to_order_rate_percent_value_new_arrivals",
            "brand_product_avg_weight",
            "brand_reorder_minimum_amount_cents",
            "brand_reorder_rate_120d",
            "brand_reorder_rate_90d",
            "brand_retailer_centroid_distance",
            "brand_retailer_charged_shipping_fraction_3months",
            "brand_retailer_charged_shipping_fraction_lifetime",
            "brand_retailer_country_adjusted_click_to_cart_rate_12w",
            "brand_retailer_country_adjusted_click_to_cart_rate_1w",
            "brand_retailer_country_adjusted_click_to_cart_rate_4w",
            "brand_retailer_country_adjusted_impression_to_click_conversion_12w",
            "brand_retailer_country_adjusted_impression_to_click_conversion_1w",
            "brand_retailer_country_adjusted_impression_to_click_conversion_4w",
            "brand_retailer_country_pct_shipping_cost_over_gmv_ltd",
            "brand_retailer_geodesic_distance_in_miles_expanded",
            "brand_retailer_ip_distance_in_miles",
            "brand_retailer_same_country_expanded",
            "brand_retailer_same_state",
            "brand_retailer_tradezone_avg_delivery_days_trailing_30days",
            "brand_retailer_tradezone_distribution_retailer_tz_c1_dp_brand_token_c1_p25_recency_search_click_rate",
            "brand_retailer_tradezone_distribution_retailer_tz_c1_dp_brand_token_c1_p25_recency_search_weighted_engagement_rate",
            "brand_retailer_tradezone_mean_brand_order_volume_8w",
            "brand_retailer_tradezone_num_cart_adds_12w_scaled",
            "brand_retailer_tradezone_num_cart_adds_1w_scaled",
            "brand_retailer_tradezone_num_cart_adds_4w_scaled",
            "brand_retailer_tradezone_num_clicks_12w_scaled",
            "brand_retailer_tradezone_num_clicks_1w_scaled",
            "brand_retailer_tradezone_num_clicks_4w_scaled",
            "brand_retailer_tradezone_num_impressions_12w_scaled",
            "brand_retailer_tradezone_num_impressions_1w_scaled",
            "brand_retailer_tradezone_num_impressions_4w_scaled",
            "brand_return_cured_num_brand_orders_ltd",
            "brand_return_cured_return_rate_ltd",
            "brand_return_cured_total_gmv_ltd",
            "brand_return_rate",
            "brand_return_rate_v2",
            "brand_total_commission_dollars_ltd",
            "brand_total_gmv_3m",
            "brand_total_gmv_ltd",
            "brand_total_returned_gmv_ltd",
            "brand_total_shipping_cost_fraction_3months",
            "brand_total_shipping_cost_fraction_lifetime",
            "brand_wholesale_as_pct_of_retail_price_new_arrivals",
            "current_brand_brand_age_on_faire_days",
            "current_brand_brand_avg_delivery_days_all_time",
            "current_brand_brand_avg_fulfillment_days_all_time",
            "current_brand_brand_click_to_cart_rate_12w",
            "current_brand_brand_impression_to_click_rate_12w",
            "current_brand_brand_insider_fraction_gmv_ltd",
            "current_brand_brand_insider_gmv_ltd",
            "current_brand_brand_num_brand_orders_ltd",
            "current_brand_brand_num_clicks_12w",
            "current_brand_brand_num_insider_brand_orders_ltd",
            "current_brand_brand_reorder_minimum_amount_cents",
            "current_brand_brand_return_rate",
            "current_brand_brand_total_commission_dollars_ltd",
            "current_brand_brand_total_gmv_ltd",
            "current_brand_candidate_brand_multi_tower_v1_cosine_similarity",
            "current_brand_candidate_brand_multi_tower_v2_cosine_similarity",
            "current_brand_retailer_brand_days_since_last_cart_item_added",
            "last_query_brand_query_click_to_cart_rate_4w",
            "last_query_brand_query_fraction_rates_from_add_to_cart_180d",
            "last_query_brand_query_fraction_rates_from_click_180d",
            "last_query_brand_query_impression_to_click_rate_1w",
            "last_query_brand_query_impression_to_click_rate_4w",
            "last_query_brand_query_num_impressions_1w",
            "last_query_brand_query_num_impressions_4w",
            "last_query_current_brand_brand_query_fraction_rates_from_add_to_cart_180d",
            "last_query_current_brand_brand_query_fraction_rates_from_click_180d",
            "last_query_current_brand_brand_query_num_impressions_4w",
            "retailer_amount_cents_total_gmv_ltd",
            "retailer_amount_cents_total_returned",
            "retailer_atc_fraction_brand_catalog_fraction_taxonomy_cosine_similarity",
            "retailer_avg_ordered_product_wholesale_price_ntile_16w",
            "retailer_avg_ordered_product_wholesale_price_over_taxonomy_mean_4w",
            "retailer_brand_cart_before",
            "retailer_brand_click_before",
            "retailer_brand_days_since_last_cart_item_added",
            "retailer_brand_days_since_last_favorite",
            "retailer_brand_days_since_last_visit",
            "retailer_brand_follow_before",
            "retailer_brand_has_kg_relationship",
            "retailer_brand_last_added_brand_multi_tower_v1_embedding_cosine_similarity",
            "retailer_brand_last_visited_brand_multi_tower_v1_embedding_cosine_similarity",
            "retailer_brand_multi_tower_embedding_v1_dot_product_with_maybe_fallback",
            "retailer_brand_multi_tower_embedding_v2_dot_product",
            "retailer_brand_multi_tower_embedding_v2_dot_product_with_maybe_fallback",
            "retailer_brand_num_brand_impressions_1w",
            "retailer_brand_num_brand_impressions_4w",
            "retailer_brand_num_brand_visits_12w",
            "retailer_brand_num_brand_visits_1w",
            "retailer_brand_num_brand_visits_4w",
            "retailer_brand_num_products_added_to_cart_12w",
            "retailer_brand_ordered_taxonomy_price_cosine_similarity",
            "retailer_brand_pytorch_deep_fm_cosine_similarity_v2",
            "retailer_brand_visit_before",
            "retailer_brand_visit_rate_4w",
            "retailer_current_term_limit_dollars",
            "retailer_fraction_discounted_orders_lifetime",
            "retailer_fraction_free_shipping_lifetime",
            "retailer_insider_fraction_brand_orders_ltd",
            "retailer_insider_fraction_gmv_ltd",
            "retailer_last_added_brands_brand_linearcf_cosine_similarity",
            "retailer_last_ordered_brands_brand_linearcf_cosine_similarity",
            "retailer_non_us_brand_page_view_4w",
            "retailer_non_us_product_add_to_cart_rate_4w",
            "retailer_non_us_product_click_through_rate_4w",
            "retailer_non_us_product_order_rate_4w",
            "retailer_num_brand_orders_ltd",
            "retailer_num_orders_8w",
            "retailer_num_scraped_pages",
            "retailer_order_volume_8w",
            "retailer_pct_brand_orders_from_apparel_brand",
            "retailer_pct_brand_orders_from_established_brand",
            "retailer_pct_brand_orders_same_continent",
            "retailer_pct_f30d_brand_gmv_3m",
            "retailer_pct_return_gmv_all_time",
            "retailer_total_gmv_ltd",
        )
    }

    @Singleton
    class Factory @Inject internal constructor(
        private val inferencePipelineServiceClient: InferencePipelineServiceClient,
        private val clock: Clock,
        private val geoIpProvider: GeoIpProvider,
        private val brandShippingCostPostalInformationDataProvider: BrandShippingPostalInformationDataProvider,
        private val requestInformationProvider: ActionScopedOptional<RequestInformation>,
        private val globalPostalCodes: GlobalPostalCodes,
        private val dataLoader: DataLoader,
    ) {
        fun <FEATURES_CONTEXT, USER_INTERACTION_CONTEXT> create(
            context: BrandRankingContext<FEATURES_CONTEXT, USER_INTERACTION_CONTEXT>,
            promotedType: String,
        ): LayoutInferenceCandidateScoringModel<RankingBrand>
            where FEATURES_CONTEXT : BrandBasedFeaturesContext,
                  USER_INTERACTION_CONTEXT : BrandBasedUserInteractionFeaturesContext {
            return LayoutInferenceConsolidatedBrandRankerV0ScoringModel(
                context = context,
                inferencePipelineServiceClient = inferencePipelineServiceClient,
                promotedType = promotedType,
                clock = clock,
                geoIpProvider = geoIpProvider,
                brandShippingCostPostalInformationDataProvider = brandShippingCostPostalInformationDataProvider,
                requestInformationProvider = requestInformationProvider,
                globalPostalCodes = globalPostalCodes,
                dataLoader = dataLoader,
            )
        }
    }
}
