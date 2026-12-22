package com.faire.catalogs.product_listing_quality.service.real_time_recommendation

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.machine_learning.sagemaker.SagemakerModel
import com.google.gson.Gson
import jakarta.inject.Inject

private const val HALLUCINATION_VALIDATION_ENDPOINT_NAME = "product-desc-reliability"

// In the future, we may use different prompts for different products, but for now we use the same prompt for all.
private const val HALLUCINATION_VALIDATION_PROMPT_NAME = "description_ai_reliability_check"
private const val HALLUCINATION_VALIDATION_PROMPT_VERSION = "V1.0"

/**
 * Calls the SageMaker endpoint for generating GPT prompts to validate whether a potential hallucination
 * is a true hallucination.
 * This class's main use is to generate and parse the JSON input and output.
 */
class SageMakerHallucinationValidationPromptGenerator @Inject internal constructor(
    private val sagemakerModel: SagemakerModel,
    gson: Gson,
) {
    private val gsonInstance = gson.newBuilder().disableHtmlEscaping().create()

    /**
     * Generates prompts for validating potential hallucinations in a generated description.
     * This method will generate one prompt for each product and hallucination keyword pair.
     */
    fun generatePrompts(
        brandName: String,
        brandDescription: String,
        products: List<ProductAndHallucinationKeywords>,
    ): Map<Token<PRODUCT>, List<HallucinationPrompts>> {
        val input = toJson(
            brandName = brandName,
            brandDescription = brandDescription,
            products = products,
        )
        val output = sagemakerModel.predictJson(HALLUCINATION_VALIDATION_ENDPOINT_NAME, input)
        return parseOutput(output)
    }

    data class ProductAndHallucinationKeywords(
        val productInfo: DescriptionRecommendationProductInfo,
        val hallucinationKeywords: List<String>,
    )

    data class HallucinationPrompts(
        val systemPrompt: String,
        val userPrompt: String,
        val keyword: String,
    )

    private fun toJson(
        brandName: String,
        brandDescription: String,
        products: List<ProductAndHallucinationKeywords>,
    ): String {
        // The SageMaker model processes a batch of (product,keyword) pairs where each entry is the information for
        // a product plus a SINGLE keyword. If there are multiple keywords for one product, we need to add an entry
        // for each (product,keyword) pair, as SageMaker will generate a separate GPT prompt for each keyword.
        val productsKeywordPairs = products.flatMap { productWithKeywords ->
            productWithKeywords.hallucinationKeywords.map { keyword ->
                productWithKeywords.productInfo.toListOfStrings(keyword)
            }
        }
        val input = mapOf(
            "brand_name" to brandName,
            "brand_description" to brandDescription,
            "products" to productsKeywordPairs,
        )
        return gsonInstance.toJson(input)
    }

    private fun parseOutput(output: String): Map<Token<PRODUCT>, List<HallucinationPrompts>> {
        val internalOutput = gsonInstance.fromJson(output, InternalOutput::class.java)
        return internalOutput.predictions.map { parseOutputItem(it) }.groupBy(
            { it.productToken },
            { it.prompts },
        )
    }

    private fun parseOutputItem(outputItem: List<String>): ParsedOutputItem {
        return ParsedOutputItem(
            productToken = getProductToken(outputItem[0]),
            prompts = HallucinationPrompts(
                systemPrompt = outputItem[1],
                userPrompt = outputItem[2],
                keyword = getKeyword(outputItem[0]),
            ),
        )
    }

    private data class InternalOutput(
        val predictions: List<List<String>>,
    )

    private data class ParsedOutputItem(
        val productToken: Token<PRODUCT>,
        val prompts: HallucinationPrompts,
    )
}

// If there is more than one keyword for one product, we will need to know which keyword the prompt is for.
// Unfortunately the model does not return the keyword with the prompt. So instead we abuse the product token,
// knowing that the SageMaker model just uses it to identify its output without really using the value.
// The alternative would be to rely on the order of the output being the same as the order of the input,
// and that seems worse to me.
// I've asked the SageMaker team to add the keyword to the output, then we can remove this weirdness.
private const val TOKEN_AND_KEYWORD_DELIMITER = ":"

private fun buildTokenAndKeyword(token: Token<PRODUCT>, keyword: String): String {
    return "${token.id}$TOKEN_AND_KEYWORD_DELIMITER$keyword"
}

private fun getProductToken(tokenAndKeyword: String): Token<PRODUCT> {
    return tokenAndKeyword.split(TOKEN_AND_KEYWORD_DELIMITER, limit = 2).first().toToken()
}

private fun getKeyword(tokenAndKeyword: String): String {
    return tokenAndKeyword.split(TOKEN_AND_KEYWORD_DELIMITER, limit = 2)[1]
}

/**
 * Formats the product information in the way the SageMaker endpoint expects it. (As a list of strings and lists.)
 */
private fun DescriptionRecommendationProductInfo.toListOfStrings(hallucinationKeyword: String): List<Any> {
    return listOf(
        buildTokenAndKeyword(productToken, hallucinationKeyword),
        HALLUCINATION_VALIDATION_PROMPT_NAME,
        HALLUCINATION_VALIDATION_PROMPT_VERSION,
        name,
        description,
        taxonomyTypeName,
        attributes,
        imageUrls,
        hallucinationKeyword,
    )
}
