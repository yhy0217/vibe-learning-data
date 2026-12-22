package com.faire.catalogs.product_listing_quality.service.real_time_recommendation

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.machine_learning.sagemaker.SagemakerModel
import com.google.gson.Gson
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val DESCRIPTION_REVISION_ENDPOINT_NAME = "product-desc-regeneration"

// In the future, we may use different prompts for different products, but for now we use the same prompt for all.
private const val RECOMMENDATION_REVISION_PROMPT_NAME = "description_auto_regenerate"
private const val RECOMMENDATION_REVISION_PROMPT_VERSION = "V1.0"

/**
 * Calls the SageMaker endpoint for generating GPT prompts to revise the description recommendation.
 * This class main use is to generate and parse the JSON input and output.
 */
@Singleton
class SageMakerReviseRecommendationPromptGenerator @Inject internal constructor(
    private val sagemakerModel: SagemakerModel,
    gson: Gson,
) {
    private val gsonInstance = gson.newBuilder().disableHtmlEscaping().create()

    fun generatePrompts(
        brandName: String,
        brandDescription: String,
        productInfo: DescriptionRecommendationProductInfo,
        recommendedDescription: String,
        hallucinationKeywords: List<String>,
    ): OutputPrompts {
        return generatePrompts(
            brandName = brandName,
            brandDescription = brandDescription,
            products = listOf(
                ProductAndExtras(
                    productInfo = productInfo,
                    recommendedDescription = recommendedDescription,
                    hallucinationKeywords = hallucinationKeywords,
                ),
            ),
        ).getValue(productInfo.productToken)
    }

    private fun generatePrompts(
        brandName: String,
        brandDescription: String,
        products: List<ProductAndExtras>,
    ): Map<Token<PRODUCT>, OutputPrompts> {
        val input = toJson(
            brandName = brandName,
            brandDescription = brandDescription,
            products = products,
        )
        val output = sagemakerModel.predictJson(DESCRIPTION_REVISION_ENDPOINT_NAME, input)
        return parseOutput(output)
    }

    data class ProductAndExtras(
        val productInfo: DescriptionRecommendationProductInfo,
        val recommendedDescription: String,
        val hallucinationKeywords: List<String>,
    ) {
        /**
         * Formats the product information in the way the SageMaker endpoint expects it. (As a list of strings and lists.)
         */
        fun toListOfStrings(): List<Any> {
            return listOf(
                productInfo.productToken.id,
                RECOMMENDATION_REVISION_PROMPT_NAME,
                RECOMMENDATION_REVISION_PROMPT_VERSION,
                productInfo.name,
                productInfo.description,
                recommendedDescription,
                productInfo.taxonomyTypeName,
                productInfo.attributes,
                productInfo.imageUrls,
                hallucinationKeywords,
            )
        }
    }

    data class OutputPrompts(
        val systemPrompt: String,
        val assistantPrompt: String,
        val userPrompt: String,
    )

    private fun toJson(
        brandName: String,
        brandDescription: String,
        products: List<ProductAndExtras>,
    ): String {
        val input = mapOf(
            "brand_name" to brandName,
            "brand_description" to brandDescription,
            "products" to products.map { it.toListOfStrings() },
        )
        return gsonInstance.toJson(input)
    }

    private fun parseOutput(output: String): Map<Token<PRODUCT>, OutputPrompts> {
        val internalOutput = gsonInstance.fromJson(output, InternalOutput::class.java)
        return internalOutput.predictions.associate { prediction ->
            val productToken = prediction[0].toToken<PRODUCT>()
            val outputPrompts = OutputPrompts(
                systemPrompt = prediction[1],
                assistantPrompt = prediction[2],
                userPrompt = prediction[3],
            )
            productToken to outputPrompts
        }
    }

    private data class InternalOutput(
        val predictions: List<List<String>>,
    )
}
