package com.faire.catalogs.product_listing_quality.real_time_recommendation

import com.faire.catalogs.product_listing_quality.real_time_recommendation.FakeSageMakerReviseRecommendationPromptGeneratorEndpoint.Companion.SYSTEM_PROMPT
import com.faire.catalogs.product_listing_quality.real_time_recommendation.FakeSageMakerReviseRecommendationPromptGeneratorEndpoint.Companion.USER_PROMPT
import com.faire.core.machine_learning.sagemaker.FakeSagemakerEndpoint
import com.google.gson.Gson
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Fake SageMaker endpoint for generating gpt prompt to validate hallucinations in description recommendation.
 */
@Singleton
internal class FakeSageMakerReviseRecommendationPromptGeneratorEndpoint @Inject constructor(
    private val gson: Gson,
) : FakeSagemakerEndpoint {
    override fun predictJson(input: String): String {
        val products = gson.fromJson(input, InputFormat::class.java).products
        require(validateProducts(products))
        return gson.toJson(
            mapOf(
                "predictions" to products.map { it.generateOutcome() },
            ),
        )
    }

  /*
   * The actual input is something like:
   * {
   *   "brand_name": "brand_name",
   *   "brand_description": "brand_description",
   *
   *   "products": [
   *     [
   *       "p_product_token_1",
   *       "description_ai_reliability_check",
   *       "V1.0",
   *       "original_name_1",
   *       "original_description_1",
   *       "ai_recommended_description_1",
   *       "taxonomy_type_name_1",
   *       ["attribute_a", "attribute_b"],
   *       ["image_url_a", "image_url_b"],
   *       ["hallucinated_keyword_1", "hallucinated_keyword_2"]
   *     ]
   *   ]
   * }
   */
    private data class InputFormat(
        val brandName: String,
        val brandDescription: String,
        val products: List<List<Any>>,
    )

    // Because this fake does not use all the fields of the input, we explicitly validate them to check that
    // the wrapper class correctly formatted the input for the endpoint. (Or at least got the types right.)
    private fun validateProducts(products: List<List<Any>>): Boolean {
        return products.all { product ->
            product.size == NUMBER_OF_FIELDS &&
                product[PRODUCT_TOKEN_IDX] is String &&
                product[PROMPT_NAME_IDX] is String &&
                product[PROMPT_VERSION_IDX] is String &&
                product[ORIGINAL_NAME_IDX] is String &&
                product[ORIGINAL_DESCRIPTION_IDX] is String &&
                product[AI_GENERATED_DESCRIPTION_IDX] is String &&
                product[TAXONOMY_TYPE_NAME_IDX] is String &&
                product[ATTRIBUTES_IDX] is List<*> &&
                (product[ATTRIBUTES_IDX] as List<*>).all { it is String } &&
                product[IMAGE_URLS_IDX] is List<*> && // image urls
                (product[IMAGE_URLS_IDX] as List<*>).all { it is String } &&
                product[HALLUCINATION_KEYWORDS_IDX] is List<*> && // hallucinated keywords
                (product[HALLUCINATION_KEYWORDS_IDX] as List<*>).all { it is String }
        }
    }

    companion object {
        const val NAME = "product-desc-regeneration"
        const val SYSTEM_PROMPT = "system_prompt_revise_recommendation"
        const val USER_PROMPT = "user_prompt"

        const val PRODUCT_TOKEN_IDX = 0
        const val PROMPT_NAME_IDX = 1
        const val PROMPT_VERSION_IDX = 2
        const val ORIGINAL_NAME_IDX = 3
        const val ORIGINAL_DESCRIPTION_IDX = 4
        const val AI_GENERATED_DESCRIPTION_IDX = 5
        const val TAXONOMY_TYPE_NAME_IDX = 6
        const val ATTRIBUTES_IDX = 7
        const val IMAGE_URLS_IDX = 8
        const val HALLUCINATION_KEYWORDS_IDX = 9
        const val NUMBER_OF_FIELDS = 10

        /** Helper method for tests to get the hallucination keywords from the input. */
        fun getHallucinationKeywords(input: String, gson: Gson): List<String> {
            val products = gson.fromJson(input, InputFormat::class.java).products
            return products.asSequence().flatMap { it[HALLUCINATION_KEYWORDS_IDX] as List<*> }.map { it as String }.toList()
        }
    }
}

private fun List<Any>.generateOutcome(): List<Any> {
    val productToken = this[0] as String
    val aiDescription = this[5] as String
    return listOf(
        productToken,
        SYSTEM_PROMPT,
        // Return the AI generated description as the assistant prompt for semi-realistic test chaining.
        // (The real endpoint would also include the ai generated description in the assistant prompt.)
        aiDescription,
        USER_PROMPT,
    )
}
