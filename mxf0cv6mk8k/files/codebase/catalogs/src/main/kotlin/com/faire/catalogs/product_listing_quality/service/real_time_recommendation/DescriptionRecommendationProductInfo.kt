package com.faire.catalogs.product_listing_quality.service.real_time_recommendation

import com.faire.catalogs.category_tree.service.C1ToLeafCategoryInfo
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT

/**
 * This class is used to store the information of a product that will be used to generate a description.
 */
data class DescriptionRecommendationProductInfo(
    val productToken: Token<PRODUCT>,
    val name: String,
    val description: String,
    val taxonomyTypeName: String,
    val c1ToLeafCategoryInfo: C1ToLeafCategoryInfo,
    val taxonomyPathIdentifiers: String,
    val attributes: List<String>,
    /** The hero image should be the first imageUrl */
    val imageUrls: List<String>,
)
