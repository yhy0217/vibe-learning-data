package com.faire.catalogs.product_listing_quality.service.real_time_recommendation

import com.faire.catalogs.category_tree.service.C1ToLeafCategoryInfo
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.machine_learning.sagemaker.SagemakerModel
import com.google.gson.Gson
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val HALLUCINATION_CHECK_ENDPOINT_NAME = "product-hallucination-keywords"

/**
 * Calls the SageMaker endpoint that validates the format of a description recommendation.
 * This class's main utility is to generate and parse the JSON input and output.
 */
@Singleton
class SageMakerHallucinationChecker @Inject internal constructor(
    private val sagemakerModel: SagemakerModel,
    gson: Gson,
) {
    private val gsonInstance = gson.newBuilder().disableHtmlEscaping().create()

    fun findPotentialHallucinations(
        brand: BrandView,
        productInfo: ProductInfo,
    ): List<String> {
        return findPotentialHallucinations(
            brand = brand,
            productInfos = listOf(productInfo),
        ).getValue(productInfo.token)
    }

    // This is private because we currently don't need to check more than one product at the time.
    private fun findPotentialHallucinations(
        brand: BrandView,
        productInfos: List<ProductInfo>,
    ): Map<Token<PRODUCT>, List<String>> {
        val input = gsonInstance.toJson(
            mapOf(
                "brand_name" to brand.name,
                "brand_description" to brand.description,
                "brand_category" to brand.categories.names,
                "is_hand_made" to brand.isHandMade,
                "is_women_owned" to brand.isWomenOwned,
                "products" to productInfos.map { it.toListOfStrings() },
            ),
        )
        val output = sagemakerModel.predictJson(HALLUCINATION_CHECK_ENDPOINT_NAME, input)
        return parseOutput(output)
    }

    private fun parseOutput(output: String): Map<Token<PRODUCT>, List<String>> {
        val internalOutput = gsonInstance.fromJson(output, InternalOutput::class.java)
        return internalOutput.predictions.associate { prediction ->
            val productToken = (prediction[0] as String).toToken<PRODUCT>()
            val hallucinations = (prediction[1] as List<*>).map { it as String }
            productToken to hallucinations
        }
    }

    data class ProductInfo(
        val token: Token<PRODUCT>,
        val name: String,
        val originalDescription: String,
        val recommendedDescription: String,
        val categories: C1ToLeafCategoryInfo,
        val attributes: List<String>,
    ) {
        fun toListOfStrings(): List<Any> {
            return listOf(token.id, name, originalDescription, recommendedDescription, categories.names, attributes)
        }
    }

    // We need a List<Any> because the SageMaker output is a mix of strings and lists of string, e.g.
    // {predictions: [['product_token', ['possible hallucination', 'possible second hallucination']]]}
    private data class InternalOutput(
        val predictions: List<List<Any>>,
    )
}
