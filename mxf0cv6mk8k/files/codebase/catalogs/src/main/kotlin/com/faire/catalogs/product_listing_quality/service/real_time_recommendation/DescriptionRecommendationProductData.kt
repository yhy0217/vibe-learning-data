package com.faire.catalogs.product_listing_quality.service.real_time_recommendation

import com.faire.catalogs.category_tree.service.C1ToLeafCategoryInfo
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.localization.LocaleKey
import com.faire.proto.data.Image

sealed interface ProductFetchResult {
    data class Found(val productView: ProductView) : ProductFetchResult
    data object ProductNotFound : ProductFetchResult
    data object MissingInformation : ProductFetchResult // The product exists, but does not have all the information we need
    data object MissingTaxonomyType : ProductFetchResult // Taxonomy type not yet assigned; may be populated by async process
}

data class BrandView(
    val token: Token<BRAND>,
    val name: String,
    val description: String,
    val categories: C1ToLeafCategoryInfo,
    val isHandMade: Boolean,
    val isWomenOwned: Boolean,
)

data class ProductView(
    val token: Token<PRODUCT>,
    val name: String,
    val description: String,
    val brand: BrandView,
    val attributes: Map<String, String>,
    val images: List<Image>,
    val taxonomyType: Token<TAXONOMY_TYPE>,
    val taxonomyTypeName: String,
    val categoryInfo: CategoryInfo,
    val hasExistingDescriptionRecommendation: Boolean,
    val localeKey: LocaleKey,
)

data class CategoryInfo(
    val categories: C1ToLeafCategoryInfo,
    val taxonomyPathIdentifier: String,
)
