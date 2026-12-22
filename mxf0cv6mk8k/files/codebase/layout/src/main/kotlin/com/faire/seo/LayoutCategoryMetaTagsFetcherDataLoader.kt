package com.faire.seo

import com.faire.common.mapToSet
import com.faire.core.cache.CacheSerializationPerformance
import com.faire.core.cache.CaffeineProvider
import com.faire.core.cache.getWithRedisCaching
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleAwareCacheKey
import com.faire.localization.LocaleKey
import com.faire.persistence.Transactor
import com.faire.seo.category_meta_tags.CategoryMetaTagsFetcher
import com.faire.seo.category_meta_tags.CategoryMetaTagsFetcher.Companion.CategoryOverride
import com.faire.seo.category_meta_tags.CategoryMetaTagsFetcher.Companion.SupplierOverride
import com.faire.seo.category_meta_tags.SeoCategoryOverrideQueries
import com.faire.seo.category_meta_tags.SeoSuppliersCategoryOverrideQueries
import com.google.inject.TypeLiteral
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Duration

@Singleton
@TagProductArea(ProductArea.SEO)
class LayoutCategoryMetaTagsFetcherDataLoader @Inject internal constructor(
    caffeineProvider: CaffeineProvider,
    private val transactor: Transactor,
) : CategoryMetaTagsFetcher.DataLoader {

    private val categoryNameOverridesCacheByNavigationPath = caffeineProvider.getWithRedisCaching(
        expireAfter = Duration.ofDays(1L),
        cacheName = "LayoutCategoryMetaTagsFetcherDataLoader.categoryOverridesCacheByNavigationPath",
        valueTypeLiteral = object : TypeLiteral<CategoryOverride>() {},
        batchLoadFunction = ::loadCategoryNameOverridesByNavigationPath,
        maximumSize = 12000L,
        serializerPerformanceMode = CacheSerializationPerformance.STANDARD,
        productArea = ProductArea.SEO,
    )

    private val supplierNameOverridesCache = caffeineProvider.getWithRedisCaching(
        expireAfter = Duration.ofDays(1L),
        cacheName = "LayoutCategoryMetaTagsFetcherDataLoader.supplierNameOverridesCache",
        valueTypeLiteral = object : TypeLiteral<SupplierOverride>() {},
        batchLoadFunction = ::loadSupplierNameOverrides,
        maximumSize = 10_000L,
        serializerPerformanceMode = CacheSerializationPerformance.STANDARD,
        productArea = ProductArea.SEO,
    )

    override fun getCategoryOverride(navigationPath: String, localeKey: LocaleKey): CategoryOverride {
        return categoryNameOverridesCacheByNavigationPath[CacheKey(navigationPath, localeKey)]!!
    }

    override fun getSupplierOverride(categoryPathIdentifier: String, localeKey: LocaleKey): String? {
        return supplierNameOverridesCache[CacheKey(categoryPathIdentifier, localeKey)]!!.nameOverride
    }

    private fun loadCategoryNameOverridesByNavigationPath(
        cacheKeys: Set<CacheKey>,
    ): Map<CacheKey, CategoryOverride> {
        return transactor.callReplicaReadOnly { session ->
            val dbSeoCategoryOverrides = SeoCategoryOverrideQueries.listAllByNavigationPath(
                session,
                cacheKeys.mapToSet { it.pathIdentifier },
            ).associateBy { it.navigationPath }

            cacheKeys.associateWith { (navigationPath, localeKey) ->
                val dbSeoCategoryOverride = dbSeoCategoryOverrides[navigationPath] ?: return@associateWith CategoryOverride()

                val localizedData = dbSeoCategoryOverride.getDataForLocale(localeKey)
                val categoryNameOverride = localizedData?.categoryNameOverride
                val categoryNameOverrideV2 = localizedData?.categoryNameOverrideV2

                CategoryOverride(
                    categoryNameOverride = categoryNameOverride,
                    categoryNameOverrideV2 = categoryNameOverrideV2,
                )
            }
        }
    }

    private fun loadSupplierNameOverrides(cacheKeys: Set<CacheKey>): Map<CacheKey, SupplierOverride> {
        return transactor.callReplicaReadOnly { session ->
            val dbSeoSuppliersCategoryOverrides = SeoSuppliersCategoryOverrideQueries.listByCategoryPathIdentifiers(
                session,
                cacheKeys.mapToSet { it.pathIdentifier },
            ).associateBy { it.categoryPathIdentifier }

            cacheKeys.associateWith { (categoryPathIdentifier, localeKey) ->
                val dbSeoSuppliersCategoryOverride =
                    dbSeoSuppliersCategoryOverrides[categoryPathIdentifier] ?: return@associateWith SupplierOverride()

                val nameOverride = dbSeoSuppliersCategoryOverride.getDataForLocale(localeKey)?.nameOverride
                SupplierOverride(nameOverride = nameOverride)
            }
        }
    }

    internal data class CacheKey(
        // categoryPathIdentifier or navigation path.
        val pathIdentifier: String,
        override val localeKey: LocaleKey,
    ) : LocaleAwareCacheKey
}
