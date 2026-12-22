package com.faire.layout.recommendations.flash_sales

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.FLASH_SALE
import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.core.cache.WireCache
import com.faire.core.time.Clock
import com.faire.layout.persistence.DbBrandTable
import com.faire.layout.persistence.DbFlashSale.Companion.getFlashSalesByTokens
import com.faire.layout.persistence.DbFlashSaleTable
import com.faire.orders.flash_sales.RealFlashSaleRetriever
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.proto.data.Brand.PrimaryCategory.ACCESSORIES
import com.faire.proto.data.Brand.PrimaryCategory.APPAREL
import com.faire.proto.data.Brand.PrimaryCategory.FOOTWEAR
import com.faire.proto.data.Brand.PrimaryCategory.MENS_ACCESSORIES
import com.faire.proto.data.Brand.PrimaryCategory.MENS_APPAREL
import com.faire.proto.data.Brand.PrimaryCategory.WOMENS_ACCESSORIES
import com.faire.proto.data.Brand.PrimaryCategory.WOMENS_APPAREL
import com.faire.proto.data.FlashSale
import com.faire.yawn.Yawn
import com.faire.yawn.project.YawnProjections
import com.faire.yawn.query.YawnSubQueryRestrictions
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

private const val BRAND_TOKEN_CHUNK_SIZE = 100
private val APPAREL_PRIMARY_CATEGORIES = listOf(
    APPAREL,
    FOOTWEAR,
    ACCESSORIES,
    MENS_APPAREL,
    MENS_ACCESSORIES,
    WOMENS_APPAREL,
    WOMENS_ACCESSORIES,
)

@Singleton
class LayoutFlashSaleRetrieverDataLoader @Inject internal constructor(
    private val clock: Clock,
    private val transactor: Transactor,
    private val wireCache: WireCache,
) : RealFlashSaleRetriever.DataLoader {
    override fun findActiveFlashSaleTokenAndBrandTokens(
        startsBefore: DateTime?,
        expiresAfter: DateTime?,
        originalBrandTokens: Set<Token<BRAND>>?,
        excludedBrandTokens: Set<Token<BRAND>>,
        excludedFlashSaleTokens: List<Token<FLASH_SALE>>,
        limit: Int?,
        channels: List<FlashSale.Channel>,
        excludeOlderThan: DateTime?,
        getOnlyApparelSales: Boolean?,
    ): Collection<Pair<Token<FLASH_SALE>, Token<BRAND>>> {
        if (channels.isEmpty()) return listOf()
        if (originalBrandTokens != null && originalBrandTokens.isEmpty()) return listOf()

        fun queryChunk(
            brandTokenChunk: Collection<Token<BRAND>>?,
        ): List<Pair<Token<FLASH_SALE>, Token<BRAND>>> {
            return transactor.callReplicaReadOnly { session ->
                val apparelBrandTokenSubquery = Yawn.createProjectedDetachedCriteria(DbBrandTable) { brands ->
                    addIn(brands.primaryCategory, APPAREL_PRIMARY_CATEGORIES)
                    if (brandTokenChunk != null) {
                        addIn(brands.token, brandTokenChunk.toList())
                    }
                    project(brands.token)
                }.distinct()
                session.createYawnProjectedCriteria(DbFlashSaleTable) { flashSales ->
                    addEq(flashSales.availableForSale, true)
                    addLe(flashSales.startAt, startsBefore ?: clock.currentDateTime())
                    addGe(flashSales.expireAt, expiresAfter ?: clock.currentDateTime())
                    addEq(flashSales.sold, false)
                    addIn(flashSales.channel, channels)
                    orderDesc(flashSales.expireAt)

                    if (brandTokenChunk != null) {
                        addIn(flashSales.brandToken, brandTokenChunk.toList())
                    }
                    if (excludedBrandTokens.isNotEmpty()) {
                        addNotIn(flashSales.brandToken, excludedBrandTokens)
                    }
                    if (excludedFlashSaleTokens.isNotEmpty()) {
                        addNotIn(flashSales.token, excludedFlashSaleTokens)
                    }
                    if (excludeOlderThan != null) {
                        addGe(flashSales.startAt, excludeOlderThan)
                    }
                    if (getOnlyApparelSales == true) {
                        add(
                            YawnSubQueryRestrictions.`in`(
                                flashSales.brandToken,
                                apparelBrandTokenSubquery,
                            ),
                        )
                    }
                    project(YawnProjections.pair(flashSales.token, flashSales.brandToken))
                }.apply {
                    if (limit != null) maxResults(limit)
                }.list()
            }
        }

        return if (originalBrandTokens == null) {
            queryChunk(brandTokenChunk = null)
        } else {
            originalBrandTokens.chunked(BRAND_TOKEN_CHUNK_SIZE).flatMap { brandTokenChunk ->
                queryChunk(brandTokenChunk = brandTokenChunk)
            }
        }
    }

    override fun findNewestActiveForBrands(
        startsBefore: DateTime?,
        brandTokens: List<Token<BRAND>>,
        excludeRetailerToken: Token<RETAILER>,
        channels: List<FlashSale.Channel>,
        excludeOlderThan: DateTime?,
    ): Collection<Token<FLASH_SALE>> {
        if (brandTokens.isEmpty() || channels.isEmpty()) return listOf()

        val tokenAndBrandTokens = findActiveFlashSaleTokenAndBrandTokens(
            startsBefore = startsBefore,
            expiresAfter = clock.currentDateTime(),
            originalBrandTokens = brandTokens.toSet(),
            excludedBrandTokens = setOf(),
            excludedFlashSaleTokens = listOf(),
            limit = null,
            channels = channels,
            excludeOlderThan = excludeOlderThan,
            getOnlyApparelSales = false,
        )

        if (tokenAndBrandTokens.isEmpty()) return listOf()

        val flashSalesByToken = getFlashSalesByTokens(tokenAndBrandTokens.map { it.first })

        return tokenAndBrandTokens
            .mapNotNull { (flashSaleToken, brandToken) ->
                flashSalesByToken[flashSaleToken]?.let { flashSale -> brandToken to flashSale }
            }
            .filterNot { (_, flashSale) -> flashSale.returnedByRetailerToken == excludeRetailerToken.id }
            .groupBy(keySelector = { it.first }, valueTransform = { it.second })
            .values
            .mapNotNull { flashSalesForBrand ->
                flashSalesForBrand.maxByOrNull { flashSale -> flashSale.expireAt ?: Long.MIN_VALUE }?.token
            }
            .map { it.toToken<FLASH_SALE>() }
    }

    override fun getFlashSalesByTokens(
        flashSaleTokens: Collection<Token<FLASH_SALE>>,
    ): Map<Token<FLASH_SALE>, FlashSale> {
        if (flashSaleTokens.isEmpty()) return mapOf()
        return wireCache.getFlashSalesByTokens(flashSaleTokens)
    }
}
