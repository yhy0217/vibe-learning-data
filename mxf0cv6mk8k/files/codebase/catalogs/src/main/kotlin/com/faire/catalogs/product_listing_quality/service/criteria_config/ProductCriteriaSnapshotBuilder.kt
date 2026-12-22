package com.faire.catalogs.product_listing_quality.service.criteria_config

import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.persistence.Transactor
import com.faire.proto.data.DetectIssuesForProductRequest
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Builder class responsible for generating a snapshot of product characteristics that are relevant for LQ score criteria.
 */
@Singleton
internal class ProductCriteriaSnapshotBuilder @Inject constructor(
    private val transactor: Transactor,
) {
    fun generateSnapshot(productToken: Token<TokenType.PRODUCT>): ProductCriteriaSnapshot {
        return transactor.callReplicaReadOnly { session ->
            val dbProduct = ProductQueries.findByToken(session, productToken)

            val description = dbProduct.getUntranslatedDescription() ?: ""
            val title = dbProduct.getUntranslatedName()
            val allImages = dbProduct.getAllProductAndOptionImages().toList()
            val imageResolutions = allImages.map { img -> shortestSide(img.width, img.height) }
            val heroImageResolution = dbProduct.getBestImage()
                ?.let { img -> shortestSide(img.width, img.height) } ?: 0
            val attributeTokens = dbProduct.getTaxonomyAttributeValues(includeDeleted = false)
                .mapToSet { it.taxonomyAttributeToken }.toList()

            buildSnapshot(
                taxonomyTypeToken = dbProduct.taxonomyTypeToken,
                description = description,
                title = title,
                productImageCount = dbProduct.images.size,
                totalImageCount = allImages.size,
                imageResolutions = imageResolutions,
                heroImageResolution = heroImageResolution,
                attributeTokens = attributeTokens,
            )
        }
    }

    fun generateSnapshot(productListingInfo: DetectIssuesForProductRequest.ProductListingInfo): ProductCriteriaSnapshot {
        val allImages = productListingInfo.images
        val imageResolutions = allImages.map { img -> shortestSide(img.width, img.height) }
        val heroImageResolution = productListingInfo.heroImage.firstOrNull()
            ?.let { img -> shortestSide(img.width, img.height) } ?: 0
        val attributeTokens = productListingInfo.attributeValues
            .mapNotNull { it.attribute?.token?.toToken<TAXONOMY_ATTRIBUTE>() }
            .distinct()

        return buildSnapshot(
            taxonomyTypeToken = productListingInfo.taxonomyTypeToken?.toToken(),
            description = productListingInfo.description ?: "",
            title = productListingInfo.name ?: "",
            productImageCount = allImages.size,
            totalImageCount = allImages.size,
            imageResolutions = imageResolutions,
            heroImageResolution = heroImageResolution,
            attributeTokens = attributeTokens,
        )
    }

    private fun buildSnapshot(
        taxonomyTypeToken: Token<TokenType.TAXONOMY_TYPE>?,
        description: String,
        title: String,
        productImageCount: Int,
        totalImageCount: Int,
        imageResolutions: List<Int>,
        heroImageResolution: Int,
        attributeTokens: List<Token<TAXONOMY_ATTRIBUTE>>,
    ): ProductCriteriaSnapshot {
        return ProductCriteriaSnapshot(
            taxonomyTypeToken = taxonomyTypeToken,
            descriptionPresent = description.isNotBlank(),
            descriptionLength = description.length,
            descriptionCaseRatio = caseRatio(description),
            titleLength = title.length,
            titleCaseRatio = caseRatio(title),
            productImageCount = productImageCount,
            totalImageCount = totalImageCount,
            minImageResolution = imageResolutions.minOrNull() ?: 0,
            medianImageResolution = medianOf(imageResolutions),
            heroImageResolution = heroImageResolution,
            attributeTokens = attributeTokens,
            attributeCount = attributeTokens.size,
        )
    }

    private fun caseRatio(text: String): Double {
        val lowerCount = text.count { it.isLowerCase() }
        val totalCaseCount = text.count { it.isUpperCase() || it.isLowerCase() }
        return lowerCount / (totalCaseCount.takeIf { it > 0 } ?: 1).toDouble()
    }

    private fun medianOf(values: List<Int>): Int {
        if (values.isEmpty()) return 0
        val sorted = values.sorted()
        val middle = sorted.size / 2
        return if (sorted.size % 2 == 0) (sorted[middle - 1] + sorted[middle]) / 2 else sorted[middle]
    }

    private fun shortestSide(width: Long?, height: Long?): Int =
        minOf((width ?: 0L).toInt(), (height ?: 0L).toInt())
}
