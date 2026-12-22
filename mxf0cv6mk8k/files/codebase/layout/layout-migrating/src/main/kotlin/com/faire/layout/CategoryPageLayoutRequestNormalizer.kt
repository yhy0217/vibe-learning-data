package com.faire.layout

import com.faire.api.ApiException
import com.faire.category.CategoryTree
import com.faire.category.CategoryValidator
import com.faire.category.GeneralizedCategory
import com.faire.category.GeneralizedCategoryResponse
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.CategoryPageLayoutRequest
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.RETAILER_LAYOUT_ELEMENTS)

@Singleton
class CategoryPageLayoutRequestNormalizer @Inject internal constructor(
    private val categoryValidator: CategoryValidator,
) {
    // TODO(Tom Ma): Generalize request normalization methods in a centralized place
    fun normalize(
        request: CategoryPageLayoutRequest,
        getNavigationTree: () -> CategoryTree? = { null },
    ): CategoryPageLayoutRequest {
        val categoryPathIdentifier = request.navigationPath ?: request.pathIdentifier
        if (categoryPathIdentifier == null) {
            // for PREORDER_PAGE we don't require a category path identifier
            if (request.pageType == CategoryPageLayoutRequest.PageType.PREORDER_PAGE) {
                // TODO(FD-265110): in order to migrate this we need to infer pageType=PREORDER_PAGE from the provided
                // preorder filter key
                return request
            }
            throw ApiException.badRequest("Null or blank navigation path filter key")
        }

        val normalizedFilterKeys = categoryValidator.getValidatedCategoryAndNormalizedFilterKeys(
            filterKeys = request.filterKeys,
        ).normalizedFilterKeys

        val (config, navigationPath) = when (
            val category = categoryValidator.parseGeneralizedCategory(
                nameOrPathIdentifier = categoryPathIdentifier,
                retailerTree = getNavigationTree(),
            )
        ) {
            is GeneralizedCategoryResponse.Invalid -> {
                logger.error(
                    "[CategoryValidator]$categoryPathIdentifier is not a valid category: ${category.reason}",
                    metadata = mapOf("faire.categoryPathIdentifier" to categoryPathIdentifier),
                )
                null to categoryPathIdentifier
            }
            is GeneralizedCategory -> category.config().withExtraKeys(normalizedFilterKeys) to category.navigationPath()
        }

        val pageType = when {
            config?.pageType == null -> request.pageType
            request.pageType != null && request.pageType != config.pageType -> {
                logger.warn {
                    "[CategoryValidator]got inconsistent page type specified: ${request.pageType} vs ${config.pageType}"
                }
                request.pageType
            }
            else -> config.pageType
        }

        return request.copy(
            pathIdentifier = navigationPath,
            filterKeys = config?.filterKeys ?: normalizedFilterKeys,
            pageType = pageType,
            returnRetrievalAndRankingDebugInfo = request.returnRetrievalAndRankingDebugInfo,
        )
    }
}
