package com.faire.layout.retailers

import com.faire.category.CategoryTree
import com.faire.category.CategoryTreeService
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.addIfNotNull
import com.faire.common.toToken
import com.faire.core.time.Clock
import com.faire.product.ProductRecommendationHelper
import com.faire.proto.data.Category
import com.faire.proto.data.SearchBrandProductsRpcRequest.Caller
import com.faire.proto.data.StyleQuiz.StyleQuizStoreType
import com.faire.retailers.pre_signup_activities.CategoryPathC3Truncator
import com.faire.retailers.pre_signup_activities.RetailerPreSignUpActivity
import com.faire.retailers.pre_signup_activities.RetailerPreSignupActivitiesService
import com.faire.search.SearchBrandProductsClient
import com.faire.search.client.utils.RequestPaginationData
import com.google.inject.Provider
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime
import org.joda.time.Days

private const val NUM_PRODUCT_FROM_BRAND_TO_RETRIEVE = 1L

@Singleton
internal class LayoutRetailerPreSignupActivitiesService @Inject constructor(
    private val clock: Clock,
    private val categoryTreeService: CategoryTreeService,
    private val productRecommendationHelperProvider: Provider<ProductRecommendationHelper>,
    private val searchBrandProductsClient: SearchBrandProductsClient,
) : RetailerPreSignupActivitiesService {

    override fun fetchLoggedOutSignalProducts(
        retailerPreSignUpActivity: RetailerPreSignUpActivity,
        lookBackDays: Int,
    ): List<Token<PRODUCT>> {
        val daysFromRetailerSignUp = retailerPreSignUpActivity
            .retailerCreatedAt?.daysBetween(clock.currentDateTime()) ?: return listOf()
        if (daysFromRetailerSignUp > lookBackDays) return listOf()

        val preSignupActivities = retailerPreSignUpActivity.activities
        val showProducts: MutableList<Token<PRODUCT>> = mutableListOf()

        for (activity in preSignupActivities) {
            val productToken = activity.productToken
            val brandToken = activity.brandToken

            val productsFromSignal = when {
                productToken != null -> listOf(productToken.toToken())
                brandToken != null -> getTopProductFromBrand(brandToken.toToken())
                else -> listOf()
            }

            showProducts.addAll(productsFromSignal)
        }

        return showProducts.distinct()
    }

    override fun fetchLoggedOutSignalCategories(retailerPreSignUpActivity: RetailerPreSignUpActivity): List<Category> {
        val preSignupActivities = retailerPreSignUpActivity.activities
        val retailerToken = retailerPreSignUpActivity.retailerToken
        val categories = mutableListOf<Category>()
        val categoryTree = categoryTreeService.getTree(retailerToken)

        for (activity in preSignupActivities) {
            val productToken = activity.productToken
            val pathIdentifier = activity.categoryPathIdentifier

            val category = when {
                productToken != null -> getLoggedOutSignalCategoryByProduct(productToken.toToken(), categoryTree)
                pathIdentifier != null -> getLoggedOutSignalCategoryByPathIdentifier(pathIdentifier, categoryTree)
                else -> null
            }

            categories.addIfNotNull(category)
        }

        return categories.distinct()
    }

    override fun fetchLoggedOutSignalBrands(
        retailerPreSignUpActivity: RetailerPreSignUpActivity,
    ): List<Token<BRAND>> {
        TODO("Not yet implemented")
    }

    override fun fetchLoggedOutSignalC3s(retailerPreSignUpActivity: RetailerPreSignUpActivity): List<String> {
        TODO("Not yet implemented")
    }

    override fun fetchLoggedOutSignalCategoryPaths(retailerToken: Token<RETAILER>): Set<String> {
        TODO("Not yet implemented")
    }

    override fun fetchProductsToCategoryPathsMapFromLoggedOutSignal(
        retailerToken: Token<RETAILER>,
        lookBackDays: Int,
    ): Map<Token<PRODUCT>, Set<String>> {
        TODO("Not yet implemented")
    }

    override fun getInferredStoreTypeFromPreSignUpActivity(retailerToken: Token<RETAILER>): StyleQuizStoreType {
        TODO("Not yet implemented")
    }

    private fun getTopProductFromBrand(brandToken: Token<BRAND>): List<Token<PRODUCT>> {
        return searchBrandProductsClient.searchBrandProducts(
            caller = Caller.LAYOUT_RETAILER_PRE_SIGNUP,
            brandToken = brandToken,
            paginationData = RequestPaginationData(
                pageNumber = 1L,
                pageSize = NUM_PRODUCT_FROM_BRAND_TO_RETRIEVE,
            ),
        ).productTokens
    }

    private fun getLoggedOutSignalCategoryByProduct(
        productToken: Token<PRODUCT>,
        categoryTree: CategoryTree,
    ): Category? {
        val productTaxonomyAndCategory = productRecommendationHelperProvider.get().getTaxonomyTypesAndCategoriesForProducts(
            listOf(productToken),
            categoryTree,
        )[productToken]

        val categoryPathIdentifiersByLevel = productTaxonomyAndCategory?.categoryPathIdentifiersByLevel.orEmpty()
        val pathIdentifiers = CategoryPathC3Truncator.collectC3PathIdentifiers(categoryPathIdentifiersByLevel) +
            categoryPathIdentifiersByLevel[2].orEmpty()

        return pathIdentifiers.firstNotNullOfOrNull { categoryTree.findCategoryByPathIdentifier(it) }
    }

    private fun getLoggedOutSignalCategoryByPathIdentifier(
        pathIdentifier: String,
        categoryTree: CategoryTree,
    ): Category? {
        val category = categoryTree.findCategoryByPathIdentifier(pathIdentifier)
        val treeLevel = category?.treeLevel

        return if (treeLevel != null && treeLevel > 1) {
            category
        } else {
            null
        }
    }

    private fun DateTime.daysBetween(now: DateTime): Int {
        return Days.daysBetween(this, now).days
    }
}
