package com.faire.catalogs.product_listing_quality.real_time_recommendation

import com.faire.catalogs.product_listing_quality.real_time_recommendation.FakeSageMakerHallucinationValidationPromptGeneratorEndpoint.Companion.SYSTEM_PROMPT
import com.faire.core.machine_learning.sagemaker.FakeSagemakerEndpoint
import com.google.gson.Gson
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Fake SageMaker endpoint for generating gpt prompt to validate hallucinations in description recommendation.
 */
@Singleton
internal class FakeSageMakerHallucinationValidationPromptGeneratorEndpoint @Inject constructor(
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
   *
   *   "products": [
   *     [
   *       "p_product_token_1",
   *       "description_ai_reliability_check",
   *       "V1.0",
   *       "original_name_1",
   *       "original_description_1",
   *       "taxonomy_type_name_1",
   *       ["attribute_a", "attribute_b"],
   *       ["image_url_a", "image_url_b"],
   *       "hallucinated_keyword_1"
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
            product.size == 9 &&
                product[0] is String && // product token
                product[1] is String && // prompt name
                product[2] is String && // prompt version
                product[3] is String && // original name
                product[4] is String && // original description
                product[5] is String && // taxonomy type name
                product[6] is List<*> && // attributes
                (product[6] as List<*>).all { it is String } &&
                product[7] is List<*> && // image urls
                (product[7] as List<*>).all { it is String } &&
                product[8] is String // hallucinated keyword
        }
    }

    companion object {
        const val NAME = "product-desc-reliability"
        /**
         * The special token returns a preformatted string that is copied from a playbook calling the real endpoint.
         * This ensures that we can parse the real output and don't accidentally return something slightly different.
         */
        const val SPECIAL_TOKEN_FOR_REAL_OUTPUT = "p_very_special_token"
        const val REAL_SYSTEM_PROMPT = "Determine if the product information explicitly mentions or directly supports " +
            "the keyword. Provide a 'yes' or 'no' response."
        val REAL_USER_PROMPT = """
      -Product Name: original_name_1
      -Product Description: original_description_1
      -Product Attributes: attribute_a, attribute_b
      -Brand Name: brand_name
      -Brand Description: brand_description
      -Product Type: taxonomy_type_name_1
      -Keyword: hallucinated_keywords

      Does the product information support the keyword in a broader sense, considering abbreviations or stylized versions of the word?      
        """.trimIndent()
        private val SPECIAL_RETURN =
            "{'predictions': [['p_very_special_token:hallucinated_keyword', \"$REAL_SYSTEM_PROMPT\", '$REAL_USER_PROMPT']]}"
        const val SYSTEM_PROMPT = "system_prompt_hallucination_validation"
    }
}

private fun List<Any>.generateOutcome(): List<Any> {
    val productToken = this[0] as String
    val hallucination = this[8] as String
    return listOf(
        productToken,
        SYSTEM_PROMPT,
        "Keyword: $hallucination\n\nDoes the product information support the keyword?\n",
    )
}
