package com.faire.seo.producers

import com.faire.category.CategoryTree
import com.faire.category.CategoryTreeService
import com.faire.common.UrlFactory
import com.faire.common.getRelative
import com.faire.core.session.CurrentUser
import com.faire.layout.persistence.TaxonomyQueries
import com.faire.localization.LocaleKey
import com.faire.persistence.Transactor
import com.faire.producers.api.Batched
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.seo.ProductTypeLinkingEligibilityChecker
import com.faire.seo.support.AttributeNameAndProductTypePathUtils
import com.faire.seo.support.CanonicalUrlConstants.Companion.PRODUCT_TYPE_PATH
import com.faire.taxonomy.C4CategoryTreeNodesVisibilityResolver
import jakarta.inject.Inject
import jakarta.inject.Qualifier
import jakarta.inject.Singleton
import misk.scope.ActionScoped
import okhttp3.HttpUrl

private const val C3_TREE_LEVEL = 3
private const val C4_TREE_LEVEL = 4

@Qualifier
@Retention(AnnotationRetention.RUNTIME)
@Target(AnnotationTarget.VALUE_PARAMETER)
internal annotation class ProductGridCtaLink

@Singleton
internal open class ProductGridCtaLinkProducer @Inject constructor(
    private val categoryTreeService: CategoryTreeService,
    private val productTypeLinkingEligibilityChecker: ProductTypeLinkingEligibilityChecker,
    private val urlFactoryBuilderProvider: UrlFactory.Builder.Provider,
    @CurrentUser private val localeKeyProvider: ActionScoped<LocaleKey>,
    private val c4CategoryTreeNodesVisibilityResolver: C4CategoryTreeNodesVisibilityResolver,
    private val transactor: Transactor,
) : Producer {
    @Produces
    open fun produces(
        @Batched(1) filterKeyToCategoryOrTaxonomyDataMap: Map<String, CategoryOrTaxonomyData?>,
    ): Map<String, String?> {
        val linkToRealC4 by lazy { c4CategoryTreeNodesVisibilityResolver.isEnabled() }
        return filterKeyToCategoryOrTaxonomyDataMap.mapValues { (_, categoryOrTaxonomyData) ->
            buildCtaLink(categoryOrTaxonomyData) { linkToRealC4 }
        }
    }

    internal fun buildCtaLink(
        categoryOrTaxonomyData: CategoryOrTaxonomyData?,
        linkToRealC4: () -> Boolean,
    ): String? {
        return when (categoryOrTaxonomyData?.type) {
            CategoryOrTaxonomyType.CATEGORY -> {
                val categoryPathIdentifier = categoryOrTaxonomyData.category?.pathIdentifier
                    ?: return null

                buildCategoryPageUrl(categoryTreeService.getTree(), categoryPathIdentifier)?.encodedPath
            }
            CategoryOrTaxonomyType.TAXONOMY -> {
                if (linkToRealC4()) {
                    return buildRealC4CtaLink(categoryOrTaxonomyData)
                }

                val groupName = categoryOrTaxonomyData.englishGroupName ?: return null
                val slug = AttributeNameAndProductTypePathUtils.toSlug(groupName).lowercase()
                val localeKey = localeKeyProvider.get()
                val categoryTree = categoryTreeService.getTree()

                for (c3PathIdentifier in getPathIdentifiers(categoryOrTaxonomyData, C3_TREE_LEVEL)) {
                    val isEligible = productTypeLinkingEligibilityChecker.isEligibleForLinking(
                        c3PathIdentifier = c3PathIdentifier,
                        taxonomyTypeGroupName = groupName,
                        localeKey = localeKey,
                    )
                    if (!isEligible) continue

                    val baseCategoryUrl = buildCategoryPageUrl(categoryTree, c3PathIdentifier) ?: continue
                    return baseCategoryUrl.newBuilder()
                        .addPathSegment(PRODUCT_TYPE_PATH)
                        .addPathSegment(slug)
                        .build()
                        .getRelative()
                }
                null
            }
            null -> null
        }
    }

    private fun buildRealC4CtaLink(categoryOrTaxonomyData: CategoryOrTaxonomyData): String? {
        val groupName = categoryOrTaxonomyData.englishGroupName ?: return null
        val localeKey = localeKeyProvider.get()
        val categoryTree = categoryTreeService.getTree()
        return getPathIdentifiers(categoryOrTaxonomyData, C4_TREE_LEVEL)
            .asSequence()
            .filter { categoryTree.findPathCategoriesByPathIdentifier(it).size == C4_TREE_LEVEL }
            .filter { c4PathIdentifier ->
                productTypeLinkingEligibilityChecker.meetsMinimumProductCount(
                    categoryPathIdentifier = c4PathIdentifier,
                    taxonomyTypeGroupName = groupName,
                    localeKey = localeKey,
                )
            }
            .firstNotNullOfOrNull { buildCategoryPageUrl(categoryTree, it)?.getRelative() }
    }

    private fun getPathIdentifiers(categoryOrTaxonomyData: CategoryOrTaxonomyData, treeLevel: Int): List<String> {
        return transactor.callReplicaReadOnly { session ->
            TaxonomyQueries.getPathIdentifiersForTaxonomyTypes(
                session,
                categoryOrTaxonomyData.taxonomyTypeTokens,
                treeLevel,
            )
        }
    }

    private fun buildCategoryPageUrl(categoryTree: CategoryTree, pathIdentifier: String): HttpUrl? {
        val pathCategories = categoryTree.findPathCategoriesByPathIdentifier(pathIdentifier)
        val categoryUrlIds = pathCategories.map { it.urlId ?: return null }
        if (categoryUrlIds.isEmpty()) return null

        return urlFactoryBuilderProvider.get().build(viewOnTheWeb = true)
            .getCategoryPageUrl(categoryUrlIds)
    }
}
