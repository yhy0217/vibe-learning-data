package com.faire.catalogs.product_listing_quality.service.real_time_recommendation

import com.faire.catalogs.category_tree.persistence.queries.CategoryTreeNodeBrandQueries
import com.faire.catalogs.category_tree.persistence.queries.CategoryTreeNodeQueries
import com.faire.catalogs.category_tree.service.C1ToLeafCategoryInfo
import com.faire.catalogs.category_tree.service.ProductFaireCategoryPathResolver
import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.product_listing_quality.queries.ProductListingQualityRecommendationQueries
import com.faire.catalogs.persistence.queries.BrandQueries
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.persistence.queries.TaxonomyTypeQueries
import com.faire.category.CategoryNavigationTreeConstants.MAX_NAVIGATION_TREE_LEVEL
import com.faire.category.FaireCategoryTreeProvider.Companion.FAIRE_CATEGORY_TREE
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.common.mapNotNullToSet
import com.faire.common.toToken
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.proto.data.ProductAttributeValueSource
import com.faire.settings.CoreProductListingQualitySettings.DESCRIPTION_RECOMMENDATIONS_SPECIAL_TAXONOMY_ATTRIBUTES_V2
import com.faire.settings.Settings
import com.faire.taxonomy.C4CategoryTreeNodesVisibilityResolver
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.PRODUCT_LISTING_QUALITY)

/** The hallucination-check SageMaker endpoint reads the first three category names by index and errors on fewer. */
private const val MIN_CATEGORY_PATH_DEPTH = 3

/**
 * The depth the category tree had before real C4 nodes existed.
 *
 * Generated descriptions are persisted onto the product, so unlike consumers that merely render a category they
 * cannot be un-shown by turning the toggle back off. Stay at this depth until C4 nodes are cleared for use.
 */
private const val MAX_CATEGORY_TREE_LEVEL_BEFORE_C4 = 3

@Singleton
class DescriptionRecommendationProductViewLoader @Inject internal constructor(
    private val transactor: Transactor,
    private val settings: Settings,
    private val c4CategoryTreeNodesVisibilityResolver: C4CategoryTreeNodesVisibilityResolver,
) {
    fun load(productToken: Token<PRODUCT>): ProductFetchResult {
        return transactor.callReplicaReadOnly { session ->
            val product = ProductQueries.findByToken(session, productToken)
            val brand = BrandQueries.findByToken(session, product.brandToken)

            val taxonomyTypeToken = product.taxonomyTypeToken
                ?: return@callReplicaReadOnly ProductFetchResult.MissingTaxonomyType
            val taxonomyType = TaxonomyTypeQueries.getTypeByTokenOrNull(session, taxonomyTypeToken)
                ?: return@callReplicaReadOnly ProductFetchResult.MissingInformation

            val categoryInfo = getCategoryInfo(session, taxonomyTypeToken)
                ?: return@callReplicaReadOnly ProductFetchResult.MissingInformation

            val localeKey = product.getOriginalLocaleKey() ?: return@callReplicaReadOnly ProductFetchResult.MissingInformation

            val hasExistingDescriptionRecommendations =
                ProductListingQualityRecommendationQueries.hasExistingDescriptionRecommendations(
                    session,
                    productToken,
                )

            val brandDescription = getBrandEnglishDescription(session, brand.token)

            if (brandDescription.isBlank()) {
                return@callReplicaReadOnly ProductFetchResult.MissingInformation
            }

            val brandCategoryInfo = fetchBrandCategoryInfo(session, brand.token) ?: categoryInfo.categories

            ProductFetchResult.Found(
                ProductView(
                    token = product.token,
                    name = product.getUntranslatedName(),
                    description = product.description ?: "",
                    brand = BrandView(
                        token = brand.token,
                        name = brand.name,
                        description = brandDescription,
                        categories = brandCategoryInfo,
                        isHandMade = brand.handMade ?: false,
                        isWomenOwned = brand.womenOwned ?: false,
                    ),
                    attributes = getAttributes(session, product),
                    images = product.images.map { it.toWire() },
                    taxonomyType = taxonomyTypeToken,
                    taxonomyTypeName = taxonomyType.name,
                    categoryInfo = categoryInfo,
                    hasExistingDescriptionRecommendation = hasExistingDescriptionRecommendations,
                    localeKey = localeKey,
                ),
            )
        }
    }

    private fun getCategoryInfo(
        session: ReadSession,
        taxonomyTypeToken: Token<TAXONOMY_TYPE>,
    ): CategoryInfo? {
        val (categoryPath, taxonomyPathIdentifier) =
            ProductFaireCategoryPathResolver.resolveForTaxonomyType(
                session = session,
                taxonomyTypeToken = taxonomyTypeToken,
                maxTreeLevel = maxCategoryTreeLevel(),
            ) ?: run {
                logger.warn("No leaf categories found for taxonomy type $taxonomyTypeToken")
                return null
            }

        if (categoryPath.names.size < MIN_CATEGORY_PATH_DEPTH) {
            logger.warn(
                "Category path shallower than C$MIN_CATEGORY_PATH_DEPTH for taxonomy type $taxonomyTypeToken: " +
                    "${categoryPath.names}",
            )
            return null
        }

        return CategoryInfo(
            categories = categoryPath,
            taxonomyPathIdentifier = taxonomyPathIdentifier,
        )
    }

    private fun maxCategoryTreeLevel(): Int {
        return if (c4CategoryTreeNodesVisibilityResolver.isEnabled()) {
            MAX_NAVIGATION_TREE_LEVEL
        } else {
            MAX_CATEGORY_TREE_LEVEL_BEFORE_C4
        }
    }

    private fun getBrandEnglishDescription(session: ReadSession, brandToken: Token<BRAND>): String {
        val englishLocalizedData = BrandQueries.findByToken(session, brandToken)
            .localizedData
            .firstOrNull { it.localeKey == LocaleKey.ENGLISH }

        return englishLocalizedData?.descriptionTranslation?.text ?: ""
    }

    /**
     * The brand's primary category, describing broadly what it sells.
     *
     * Anchors on the busiest C2 rather than the busiest C3 because product counts roll up: sibling C3s split a count
     * their C2 aggregates, so a brand spread across several C3s in its main area would otherwise lose to a narrower,
     * concentrated C3 elsewhere. From there it follows the busiest branch down while the brand still has categories,
     * so the path ends where the brand's assortment does rather than at a fixed depth.
     */
    private fun fetchBrandCategoryInfo(
        session: ReadSession,
        brandToken: Token<BRAND>,
    ): C1ToLeafCategoryInfo? {
        val brandNodeEntries = CategoryTreeNodeBrandQueries.findByBrandToken(session, brandToken)
        val nodeTokens = brandNodeEntries.map { it.categoryTreeNodeToken }
        val nodesByToken = CategoryTreeNodeQueries.findByTokens(session, nodeTokens)
            .filter { !it.deleted && it.active && it.categoryTreeName == FAIRE_CATEGORY_TREE }
            .associateBy { it.token }

        val brandCategoryEntries = brandNodeEntries
            .sortedByDescending { it.estimatedProductCount }
            .mapNotNull { nodesByToken[it.categoryTreeNodeToken] }

        val busiestC2 = brandCategoryEntries.firstOrNull { it.treeLevel == 2 } ?: return null

        val maxTreeLevel = maxCategoryTreeLevel()
        var leafCategory = busiestC2
        while (leafCategory.treeLevel < maxTreeLevel) {
            val busiestChild = brandCategoryEntries.firstOrNull { it.parentNodeToken == leafCategory.token } ?: break
            leafCategory = busiestChild
        }

        if (leafCategory.treeLevel < MIN_CATEGORY_PATH_DEPTH) {
            return null
        }

        return C1ToLeafCategoryInfo.fromLeafNode(session, leafCategory)
    }

    private fun getAttributes(
        session: ReadSession,
        product: DbCatalogProduct,
    ): Map<String, String> {
        val unfilteredAttributes = product.getTaxonomyAttributeValues(includeDeleted = false)
        val specialAttributes = settings.get(DESCRIPTION_RECOMMENDATIONS_SPECIAL_TAXONOMY_ATTRIBUTES_V2)
        val specialAttributeNames = specialAttributes.mapNotNullToSet { attr -> attr.name }
        val specialAttributeTokens = specialAttributes
            .mapNotNullToSet { attr -> attr.taxonomyAttributeToken?.toToken<TAXONOMY_ATTRIBUTE>() }

        val normalAttributeValues = unfilteredAttributes.asSequence()
            .filter { attr -> attr.source == ProductAttributeValueSource.BRAND_TAG }
            .filterNot { attr -> attr.taxonomyAttribute.deleted }
            .filterNot { attr -> attr.taxonomyAttribute.name in specialAttributeNames }
            .filterNot { attr -> attr.taxonomyAttributeValue?.deleted ?: true }
            .mapNotNull { attr ->
                val attributeValue = attr.taxonomyAttributeValue ?: return@mapNotNull null
                Pair(attr.taxonomyAttribute.name, attributeValue.value.lowercase())
            }
            .toList()

        val specialAttributeValues = unfilteredAttributes.asSequence()
            .filter { attr -> attr.source == ProductAttributeValueSource.BRAND_TAG }
            .filterNot { attr -> attr.taxonomyAttribute.deleted }
            .filter { attr -> attr.taxonomyAttributeToken in specialAttributeTokens }
            .filter { attr -> !attr.strValue.isNullOrEmpty() }
            .mapNotNull { attr ->
                val value = attr.strValue ?: return@mapNotNull null
                Pair(attr.taxonomyAttribute.name, value)
            }
            .toList()

        return (normalAttributeValues + specialAttributeValues).toMap()
    }
}
