package com.faire.layout.apparel

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.mapNotNullToSet
import com.faire.core.cache.CacheSerializationPerformance
import com.faire.core.cache.CaffeineProvider
import com.faire.core.cache.getWithRedisCaching
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.DbBrandAudienceTable
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.search.apparel.ShowroomProductChecker
import com.faire.yawn.project.YawnProjection
import com.google.inject.TypeLiteral
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Duration

@Singleton
@TagProductArea(ProductArea.APPAREL_BRAND)
internal class LayoutShowroomProductChecker @Inject constructor(
    private val apparelCategoryProductCache: LayoutApparelCategoryProductCache,
    private val transactor: Transactor,
    val caffeineProvider: CaffeineProvider,
) : ShowroomProductChecker {
    private val showroomBrandCache = caffeineProvider.getWithRedisCaching(
        expireAfter = Duration.ofHours(24),
        cacheName = "LayoutShowroomProductChecker.showroomBrandCache",
        valueTypeLiteral = object : TypeLiteral<Boolean>() {},
        batchLoadFunction = ::loadShowroomBrandCache,
        maximumSize = 40_000L,
        serializerPerformanceMode = CacheSerializationPerformance.STANDARD,
        productArea = ProductArea.APPAREL_BRAND,
    )

    override fun isShowroomProductBatched(
        productData: List<ShowroomProductChecker.ProductData>,
    ): Map<Token<PRODUCT>, Boolean> {
        val productTokenToBrandTokenMap = productData.associate { it.productToken to it.brandToken }

        val taxonomyTypeTokens = productData.mapNotNullToSet { it.taxonomyTypeToken }
        val isApparelTaxonomyTypeBatched = if (taxonomyTypeTokens.isNotEmpty()) {
            apparelCategoryProductCache.isApparelTaxonomyTypeBatched(taxonomyTypeTokens)
        } else {
            mapOf()
        }
        val isApparelCategoryProductBatched = productData.associate { productDataItem ->
            val isApparel = productDataItem.taxonomyTypeToken?.let {
                isApparelTaxonomyTypeBatched[it] == true
            } ?: false
            productDataItem.productToken to isApparel
        }

        val brandsToFilter = productTokenToBrandTokenMap.filterKeys { isApparelCategoryProductBatched[it] == true }.values
        val isShowroomBrandBatched = showroomBrandCache.getAll(brandsToFilter)

        return productTokenToBrandTokenMap.mapValues { (productToken, brandToken) ->
            isApparelCategoryProductBatched[productToken] == true && isShowroomBrandBatched[brandToken] == true
        }
    }

    private fun loadShowroomBrandCache(brandTokens: Set<Token<BRAND>>): Map<Token<BRAND>, Boolean> {
        val brandTokenToIsShowroom = isShowroomBrandBatched(brandTokens)
        return brandTokens.associateWith { brandTokenToIsShowroom[it] == true }
    }

    private fun isShowroomBrandBatched(
        brandTokens: Set<Token<BRAND>>,
    ): Map<Token<BRAND>, Boolean> {
        return transactor.callPrimaryReadOnly { session ->
            session.createYawnProjectedCriteria(DbBrandAudienceTable) { row ->
                val brands = join(row.brand)
                addEq(brands.active, true)
                addIn(brands.token, brandTokens)
                project(
                    LayoutShowroomProductChecker_QueryResultProjection.create(
                        brandToken = brands.token,
                        isElevatedMidPricePointPlus = row.isElevatedMidPricePointPlus,
                    ),
                )
            }
                .list()
                .associateBy(keySelector = { it.brandToken }, valueTransform = { it.isElevatedMidPricePointPlus })
        }
    }

    fun invalidateCache(brandTokens: Collection<Token<BRAND>>) {
        showroomBrandCache.invalidateAll(brandTokens)
    }

    @YawnProjection
    data class QueryResult(
        val brandToken: Token<BRAND>,
        val isElevatedMidPricePointPlus: Boolean,
    )
}
