package com.faire.catalogs.product_listing_quality.real_time_recommendation

import com.faire.catalogs.product_listing_quality.real_time_recommendation.FakeSagemakerRecommendationFormatCheckEndpoint.Companion.BAD_RECOMMENDATION
import com.faire.catalogs.product_listing_quality.real_time_recommendation.FakeSagemakerRecommendationFormatCheckEndpoint.Companion.DESCRIPTION_PREFIX
import com.faire.core.machine_learning.sagemaker.FakeSagemakerEndpoint
import com.google.gson.Gson
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Fake SageMaker endpoint for description recommendation format check.
 *
 * It will usually return the unmodified recommendation passing the check, so that tests that just happen to call
 * this fake continue along the happy path.
 * If the recommended description starts with "Description: ", it will return "pass" but remove that prefix.
 * If the recommended description is "bad recommendation", it'll return that the description fails the check.
 */
@Singleton
class FakeSagemakerRecommendationFormatCheckEndpoint @Inject internal constructor(
    private val gson: Gson,
) : FakeSagemakerEndpoint {
    override fun predictJson(input: String): String {
        if (input.contains(SPECIAL_TOKEN_FOR_REAL_OUTPUT)) return SPECIAL_RETURN
        // If not the special token, this fake endpoint will return a reasonable output
        val products = gson.fromJson(input, InputFormat::class.java).products
        return gson.toJson(
            mapOf(
                "predictions" to products.map { it.generateOutcome() },
            ),
        )
    }

    /*
     * The actual input is something like:
     * {
     *  "products": [
     *    [
     *      "p_product_token_1",
     *      "original_description_1",
     *      "ai_recommended_description_1"
     *    ],
     *    [
     *      "product_token_2",
     *      "original_description_2",
     *      "ai_recommended_description_2"
     *    ]
     *  ]
     * }
     */
    private data class InputFormat(
        val products: List<List<String>>,
    )

    companion object {
        const val NAME = "product-description-format-check"

        /**
         * The special token returns a preformatted string that is copied from a playbook calling the real endpoint.
         * This ensures that we can parse the real output and don't accidentally return something slightly different.
         */
        const val SPECIAL_TOKEN_FOR_REAL_OUTPUT = "p_very_special_token"
        const val SPECIAL_DESCRIPTION_RESPONSE = "Colors: brushed platnum, brushed black. brushed gunmetal 48☐20-140"
        private const val SPECIAL_RETURN =
            "{'predictions': [['p_very_special_token', True, '$SPECIAL_DESCRIPTION_RESPONSE']]}"

        const val DESCRIPTION_PREFIX = "Description: "
        const val BAD_RECOMMENDATION = "bad recommendation"
    }
}

private fun List<String>.generateOutcome(): List<Any> {
    val productToken = this[0]
    val recommended = this[2]

    return when {
        // To simulate a bad recommendation, the fake will return false if the recommendation is "Bad recommendation"
        recommended.equals(BAD_RECOMMENDATION, ignoreCase = true) -> listOf(productToken, false, recommended)
        // To simulate the case where the model modified the recommendation, the fake will remove "Description: "
        // from the beginning of the recommendation if it is present.
        recommended.startsWith(DESCRIPTION_PREFIX, ignoreCase = true) -> {
            listOf(productToken, true, recommended.substring(DESCRIPTION_PREFIX.length))
        }
        else -> listOf(productToken, true, recommended)
    }
}
