package com.faire.catalogs.product_listing_quality.real_time_recommendation

import com.faire.core.machine_learning.sagemaker.FakeSagemakerEndpoint
import com.google.gson.Gson
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Fake SageMaker endpoint for detection hallucinations in description recommendation.
 *
 * It will usually return that there are no hallucinations, so that tests that just happen to call
 * this fake continue along the happy path.
 * If the recommended description contains word starting with "hallucination", it will return those words.
 */
@Singleton
internal class FakeSageMakerHallucinationCheckerEndpoint @Inject constructor(
    private val gson: Gson,
) : FakeSagemakerEndpoint {
    override fun predictJson(input: String): String {
        if (input.contains(SPECIAL_TOKEN_FOR_REAL_OUTPUT)) return SPECIAL_RETURN
        // If not the special token, this fake endpoint will return a reasonable output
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
   *   "brand_category": ["category_c1", "category_c2", "category_c3"],
   *   "is_hand_made": false,
   *   "is_women_owned": false,
   *   "products": [
   *      [
   *        "p_product_token_1",
   *        "name_1",
   *        "original_description",
   *        "recommended_description_1",
   *        ["category_c1", "category_c2", "category_c3"],
   *        ["attribute_a", "attribute_b"]
   *     ],
   *   ]
   * }
   */
    private data class InputFormat(
        val brandName: String,
        val brandDescription: String,
        val brandCategory: List<String>,
        val isHandMade: Boolean,
        val isWomenOwned: Boolean,
        val products: List<List<Any>>,
    )

    // Because this fake does not use all the fields of the input, we explicitly validate them to check that
    // the wrapper class correctly formatted the input for the endpoint. (Or at least got the types right.)
    private fun validateProducts(products: List<List<Any>>): Boolean {
        return products.all { product ->
            product.size == NUMBER_OF_FIELDS &&
                product[PRODUCT_TOKEN_IDX] is String &&
                product[PROMPT_NAME_IDX] is String &&
                product[ORIGINAL_DESCRIPTION_IDX] is String &&
                product[AI_GENERATED_DESCRIPTION_IDX] is String &&
                product[PRODUCT_CATEGORIES_IDX] is List<*> &&
                (product[PRODUCT_CATEGORIES_IDX] as List<*>).all { it is String } &&
                (product[PRODUCT_CATEGORIES_IDX] as List<*>).size == 3 && // There should always be exactly 3 categories
                product[ATTRIBUTES_IDX] is List<*> &&
                (product[ATTRIBUTES_IDX] as List<*>).all { it is String }
        }
    }

    companion object {
        const val NAME = "product-hallucination-keywords"
        /**
         * The special token returns a preformatted string that is copied from a playbook calling the real endpoint.
         * This ensures that we can parse the real output and don't accidentally return something slightly different.
         */
        const val SPECIAL_TOKEN_FOR_REAL_OUTPUT = "p_very_special_token"
        val SPECIAL_HALLUCINATIONS = listOf("platinum", "S")
        private const val SPECIAL_RETURN = "{'predictions': [['p_very_special_token', ['platinum', 'S']]]}"

        const val PRODUCT_TOKEN_IDX = 0
        const val PROMPT_NAME_IDX = 1
        const val ORIGINAL_DESCRIPTION_IDX = 2
        const val AI_GENERATED_DESCRIPTION_IDX = 3
        const val PRODUCT_CATEGORIES_IDX = 4
        const val ATTRIBUTES_IDX = 5
        const val NUMBER_OF_FIELDS = 6
    }
}

private fun List<Any>.generateOutcome(): List<Any> {
    val productToken = this[0] as String
    val recommended = this[3] as String

    // To simulate finding hallucinations, the fake will return all words starting with "hallucination"
    val hallucinations = recommended.split(" ").filter { it.startsWith("hallucination", ignoreCase = true) }

    return listOf(productToken, hallucinations)
}
