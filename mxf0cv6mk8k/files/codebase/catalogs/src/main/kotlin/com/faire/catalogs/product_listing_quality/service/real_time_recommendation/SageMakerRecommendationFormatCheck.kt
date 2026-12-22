package com.faire.catalogs.product_listing_quality.service.real_time_recommendation

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.machine_learning.sagemaker.SagemakerModel
import com.google.gson.Gson
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val DESCRIPTION_FORMAT_CHECK_ENDPOINT_NAME = "product-description-format-check"

/**
 * Calls the SageMaker endpoint that validates the format of a description recommendation.
 * This class's main utility is to generate and parse the JSON input and output.
 */
@Singleton
class SageMakerRecommendationFormatCheck @Inject internal constructor(
    private val sagemakerModel: SagemakerModel,
    gson: Gson,
) {
    private val gsonInstance = gson.newBuilder().disableHtmlEscaping().create()

    fun checkFormat(
        productToken: Token<PRODUCT>,
        originalDescription: String,
        recommendedDescription: String,
    ): FormatCheckResult {
        return checkFormats(
            listOf(
                ProductInput(
                    productToken = productToken,
                    originalDescription = originalDescription,
                    recommendedDescription = recommendedDescription,
                ),
            ),
        ).getValue(productToken)
    }

    // This is private because we currently don't need to check more than one product at the time.
    private fun checkFormats(
        products: List<ProductInput>,
    ): Map<Token<PRODUCT>, FormatCheckResult> {
        val input = gsonInstance.toJson(
            mapOf(
                "products" to products.map { it.toStringList() },
            ),
        )
        val output = sagemakerModel.predictJson(DESCRIPTION_FORMAT_CHECK_ENDPOINT_NAME, input)
        return parseOutput(output)
    }

    private fun parseOutput(output: String): Map<Token<PRODUCT>, FormatCheckResult> {
        val internalOutput = gsonInstance.fromJson(output, InternalOutput::class.java)
        return internalOutput.predictions.associate { prediction ->
            val productToken = (prediction[0] as String).toToken<PRODUCT>()
            val passes = prediction[1] as Boolean
            val cleanedRecommendedDescription = prediction[2] as String
            productToken to if (passes) {
                FormatCheckResult.PASS(cleanedRecommendedDescription)
            } else {
                FormatCheckResult.FAIL
            }
        }
    }

    sealed interface FormatCheckResult {
        data class PASS(val cleanedRecommendedDescription: String) : FormatCheckResult
        data object FAIL : FormatCheckResult
    }

    private data class ProductInput(
        val productToken: Token<PRODUCT>,
        val originalDescription: String,
        val recommendedDescription: String,
    ) {
        fun toStringList(): List<String> {
            return listOf(productToken.id, originalDescription, recommendedDescription)
        }
    }

    // We need a List<Any> because the SageMaker output is a mix of strings and booleans, e.g.
    // {predictions: [['product_token', true, 'cleaned description']]}
    private data class InternalOutput(
        val predictions: List<List<Any>>,
    )
}
