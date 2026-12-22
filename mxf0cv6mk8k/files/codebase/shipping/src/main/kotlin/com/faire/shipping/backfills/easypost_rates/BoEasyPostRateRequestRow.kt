package com.faire.shipping.backfills.easypost_rates

import com.google.gson.annotations.SerializedName

internal data class BoEasyPostRateRequestRow(
    @SerializedName("bo_token") val boToken: String? = null,
    @SerializedName("brand_token") val brandToken: String? = null,
    @SerializedName("retailer_token") val retailerToken: String? = null,
    @SerializedName("ship_from_address_token") val shipFromAddressToken: String? = null,
    @SerializedName("shipping_address_token") val shippingAddressToken: String? = null,
    @SerializedName("brand_currency") val brandCurrency: String? = null,
    @SerializedName("is_internal") val isInternal: Boolean? = null,
    @SerializedName("bo_weight_prediction_lb") val boWeightPredictionLb: Double? = null,
    @SerializedName("bo_volume_prediction_cubic_inches") val boVolumePredictionCubicInches: Double? = null,
    @SerializedName("bo_number_of_parcels_prediction") val boNumberOfParcelsPrediction: Double? = null,
    @SerializedName("handling_fee_cents") val handlingFeeCents: Double? = null,
)

internal data class BoEasyPostRateResultRow(
    @SerializedName("bo_token") val boToken: String,
    val status: String,
    val reason: String? = null,
    @SerializedName("error_message") val errorMessage: String? = null,
    val features: Map<String, Double?> = mapOf(),
)
