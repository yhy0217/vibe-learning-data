// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product

import com.faire.api.ApiException.Companion.notFound
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.persistence.EntityWithTokenQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.Product.LifecycleState.SOFT_DELETED
import com.faire.proto.data.Product.LifecycleState.UNPUBLISHED
import com.faire.proto.data.Product.State.FOR_SALE
import com.faire.proto.data.Product.State.SALES_PAUSED
import com.faire.proto.data.ProductOption.OrderabilityType.PREORDER
import com.faire.yawn.Yawn.Companion.createProjectedDetachedCriteria
import com.faire.yawn.YawnTableDef
import com.faire.yawn.project.YawnProjection
import com.faire.yawn.project.YawnProjections
import com.faire.yawn.query.YawnCompilationContext
import com.faire.yawn.query.YawnQueryCriterion
import com.faire.yawn.query.YawnQueryRestriction
import com.faire.yawn.query.YawnRestrictions
import org.hibernate.criterion.Criterion
import org.hibernate.criterion.Restrictions
import org.hibernate.type.StandardBasicTypes
import org.joda.time.DateTime

/**
 * States for which we wish to track / count inventory
 */
private val BRAND_INVENTORY_LIFECYCLE_STATES = listOf(PUBLISHED, UNPUBLISHED)

/**
 * Query Class for DbBackendProductOption
 */
object ProductOptionQueries :
    EntityWithTokenQueries<DbBackendProductOption, PRODUCT_OPTION>(DbBackendProductOption::class.java) {

    fun findPublishedByToken(session: ReadSession, productOptionToken: Token<PRODUCT_OPTION>): DbBackendProductOption {
        return session.createYawnCriteria(DbBackendProductOptionTable) { productOptions ->
            addEq(productOptions.token, productOptionToken)
            addEq(productOptions.states.lifecycleState, PUBLISHED)
        }.uniqueResult() ?: throw notFound(productOptionToken)
    }

    fun countPublishedProductsWithoutWeightsForBrand(
        session: ReadSession,
        brandToken: Token<BRAND>,
    ): Long {
        val publishedProductIds = createProjectedDetachedCriteria(DbBackendProductTable) { products ->
            addEq(products.states.lifecycleState, PUBLISHED)
            addEq(products.brandToken, brandToken)
            project(products.id)
        }

        return session.createYawnProjectedCriteria(DbBackendProductOptionTable) { productOptions ->
            val physicalMeasurements = join(productOptions.physicalMeasurements)
            addEq(productOptions.states.lifecycleState, PUBLISHED)
            addIn(productOptions.product.foreignKey, publishedProductIds)
            addOr(
                YawnRestrictions.isNull(physicalMeasurements.weightValue),
                YawnRestrictions.isNull(physicalMeasurements.massUnit),
            )
            project(YawnProjections.countDistinct(productOptions.id))
        }.uniqueResult()!!
    }

    fun countPublishedProducts(
        session: ReadSession,
        brandToken: Token<BRAND>,
    ): Long {
        return session.createYawnProjectedCriteria(DbBackendProductOptionTable) { productOptions ->
            val products = join(productOptions.product)
            addEq(products.brandToken, brandToken)
            addIn(products.states.lifecycleState, BRAND_INVENTORY_LIFECYCLE_STATES)
            addEq(productOptions.states.lifecycleState, PUBLISHED)
            addIn(productOptions.states.state, setOf(FOR_SALE, SALES_PAUSED))
            project(YawnProjections.count(productOptions.id))
        }.uniqueResult()!!
    }

    fun getTokensByBrandCodes(
        session: ReadSession,
        brandToken: Token<BRAND>,
        brandCodes: Collection<String>,
    ): Map<String, List<Token<PRODUCT_OPTION>>> {
        return brandCodes.asSequence()
            .chunked(100) { chunk ->
                session.createYawnProjectedCriteria(DbBackendProductOptionTable) { productOptions ->
                    addEq(productOptions.brandToken, brandToken)
                    addNotEq(productOptions.states.lifecycleState, SOFT_DELETED)
                    addIn(productOptions.brandCode, chunk)
                    project(YawnProjections.pair(productOptions.brandCode, productOptions.token))
                }.list()
            }
            .flatten()
            .groupBy(keySelector = { it.first!! }, valueTransform = { it.second })
    }

    fun hasActivePreorderOptionForBrand(session: ReadSession, brandToken: Token<BRAND>): Boolean {
        return session.createYawnCriteria(DbBackendProductOptionTable) { productOptions ->
            val products = join(productOptions.product)
            addEq(productOptions.brandToken, brandToken)
            addEq(productOptions.states.lifecycleState, PUBLISHED)
            addEq(productOptions.states.state, FOR_SALE)
            addEq(productOptions.orderability.orderabilityType, PREORDER)
            addProductIsPublishedAndForSale(products)
        }.exists()
    }

    private val optionsBelongToProductChunkSize: Int

    init {
        val connectionPinLimit = 16 * 1024
        // MUST keep this in sync with the hibernate query above
        val baseQueryLength = """/* query.digest=9e17ee9c35f373cf0e4ce1617c83052b tx=gw35macjuq */
      | select /*+ MAX_EXECUTION_TIME(29882) */ count(*) as y0_ 
      | from product_options this_
      | where this_.product_token=? and this_.token in (?)
        """.trimMargin().length
        val dummyProductToken = Token.generate<PRODUCT>()
        val dummyProductOptionToken = Token.generate<PRODUCT_OPTION>()
        val baseParameterLength = dummyProductToken.id.length + dummyProductOptionToken.id.length
        val marginalQueryLengthPerToken = ", ?".length
        val marginalParameterLengthPerToken = dummyProductOptionToken.id.length
        optionsBelongToProductChunkSize =
            (connectionPinLimit - baseQueryLength - baseParameterLength) /
            (marginalQueryLengthPerToken + marginalParameterLengthPerToken)
    }

    fun brandOwnsAllProductOptions(
        session: ReadSession,
        brandToken: Token<BRAND>,
        productOptionTokens: Collection<Token<PRODUCT_OPTION>>,
    ): Boolean {
        // Use a sequence to ensure we compute the chunks one-by-one rather than mapping all at once.
        return productOptionTokens.asSequence()
            .chunked(optionsBelongToProductChunkSize)
            .all { chunk ->
                val ownedCount = session.createYawnProjectedCriteria(DbBackendProductOptionTable) { productOptions ->
                    addEq(productOptions.brandToken, brandToken)
                    addIn(productOptions.token, chunk)
                    project(YawnProjections.count(productOptions.id))
                }.uniqueResult()
                ownedCount == chunk.size.toLong()
            }
    }

    fun optionsBelongToProduct(
        session: ReadSession,
        productToken: Token<PRODUCT>,
        productOptionTokens: Collection<Token<PRODUCT_OPTION>>,
    ): Boolean {
        // Use a sequence to ensure we compute the chunks one-by-one rather than mapping all at once.
        return productOptionTokens.asSequence()
            .chunked(optionsBelongToProductChunkSize)
            .all { chunk ->
                val ownedCount = session.createYawnProjectedCriteria(DbBackendProductOptionTable) { productOptions ->
                    addEq(productOptions.productToken, productToken)
                    addIn(productOptions.token, chunk)
                    project(YawnProjections.count(productOptions.id))
                }.uniqueResult()
                ownedCount == chunk.size.toLong()
            }
    }

    fun getOrderabilityByTokens(
        session: ReadSession,
        productOptionTokens: Collection<Token<PRODUCT_OPTION>>,
    ): List<ProductOptionAndOrderabilityData> {
        return session.createYawnProjectedCriteria(DbBackendProductOptionTable) { productOptions ->
            addIn(productOptions.token, productOptionTokens)
            project(
                ProductOptionQueries_ProductOptionAndOrderabilityDataProjection.create(
                    productOptionToken = YawnProjections.groupBy(productOptions.token),
                    orderability = productOptions.orderability,
                    brandToken = productOptions.brandToken,
                ),
            )
        }.list()
    }

    fun getProductOptionCountByProductToken(
        session: ReadSession,
        productTokens: Set<Token<PRODUCT>>,
    ): Map<Token<PRODUCT>, Long> {
        return session.createYawnProjectedCriteria(DbBackendProductOptionTable) { productOptions ->
            addIn(productOptions.productToken, productTokens)
            project(
                ProductOptionCountProjection.create(
                    productToken = YawnProjections.groupBy(productOptions.productToken),
                    productOptionCount = YawnProjections.countDistinct(productOptions.token),
                ),
            )
        }.list()
            .associateBy({ it.productToken }, { it.productOptionCount })
    }

    @YawnProjection
    data class ProductOptionInventoryUpdateBySkuData(
        val productOptionToken: Token<PRODUCT_OPTION>,
        val productToken: Token<PRODUCT>,
        val brandCode: String,
        val createdAt: DateTime,
        val states: DbBackendProductOptionStatesData,
    )

    fun findNonDeletedProductOptionInventoryUpdateBySkuData(
        session: ReadSession,
        brandToken: Token<BRAND>,
        brandCodes: Collection<String>,
    ): List<ProductOptionInventoryUpdateBySkuData> {
        if (brandCodes.isEmpty()) return listOf()

        val results = mutableListOf<ProductOptionInventoryUpdateBySkuData>()
        for (chunk in brandCodes.chunked(100)) {
            results += session.createYawnProjectedCriteria(DbBackendProductOptionTable) { productOptions ->
                addEq(productOptions.brandToken, brandToken)
                addIn(productOptions.brandCode, chunk)
                addNotEq(productOptions.states.lifecycleState, SOFT_DELETED)

                @Suppress("UNCHECKED_CAST")
                project(
                    ProductOptionQueries_ProductOptionInventoryUpdateBySkuDataProjection.create(
                        productOptionToken = productOptions.token,
                        productToken = productOptions.productToken,
                        // Known to be non-null as we added non-null brand codes in the query.
                        brandCode = productOptions.brandCode as
                            YawnTableDef<DbBackendProductOption, DbBackendProductOption>.ColumnDef<String>,
                        // TODO - why did Yawn not generate this field?
                        createdAt = productOptions.ColumnDef("createdAt"),
                        states = productOptions.states,
                    ),
                )
            }.list()
        }
        return results
    }

    fun findNonDeletedProductOptionTokensToProductTokens(
        session: ReadSession,
        brandToken: Token<BRAND>,
        optionTokens: Collection<Token<PRODUCT_OPTION>>,
    ): Map<Token<PRODUCT_OPTION>, Token<PRODUCT>> {
        val results = mutableMapOf<Token<PRODUCT_OPTION>, Token<PRODUCT>>()
        // Each token adds ~16 chars to the query (10 for default token length + 3 for prefix + 3 for the "?, " in the base
        // query), and our limit for large queries is 16384, so we chunk at 800 for some buffer room
        for (chunk in optionTokens.chunked(800)) {
            results += session.createYawnProjectedCriteria(DbBackendProductOptionTable) { productOptions ->
                addIn(productOptions.token, chunk)
                addEq(productOptions.brandToken, brandToken)
                addNotEq(productOptions.states.lifecycleState, SOFT_DELETED)
                project(YawnProjections.pair(productOptions.token, productOptions.productToken))
            }.list()
                .associate { it.first to it.second }
        }
        return results
    }

    /**
     * Returns taxonomy type tokens for the given product option tokens.
     * Product options without a product or with a product that has no taxonomy type are omitted.
     */
    fun getTaxonomyTypeTokensByProductOptionTokens(
        session: ReadSession,
        productOptionTokens: Collection<Token<PRODUCT_OPTION>>,
    ): Map<Token<PRODUCT_OPTION>, Token<TAXONOMY_TYPE>?> {
        if (productOptionTokens.isEmpty()) return mapOf()
        return productOptionTokens.chunked(100).flatMap { chunk ->
            session.createYawnProjectedCriteria(DbBackendProductOptionTable) { option ->
                val products = join(option.product)
                addIn(option.token, chunk)
                project(YawnProjections.pair(option.token, products.taxonomyTypeToken))
            }.list()
        }.associate { it.first to it.second }
    }

    fun getUnitMultipliersByOptionTokens(
        session: ReadSession,
        productOptionTokens: Set<Token<PRODUCT_OPTION>>,
    ): Map<Token<PRODUCT_OPTION>, Long> {
        if (productOptionTokens.isEmpty()) return mapOf()
        return productOptionTokens.chunked(100).flatMap { chunk ->
            session.createYawnProjectedCriteria(DbBackendProductOptionTable) { option ->
                val products = join(option.product)
                addIn(option.token, chunk)
                project(YawnProjections.pair(option.token, products.orderability.unitMultiplier))
            }.list()
        }.associate { it.first to it.second }
    }

    fun findProductOptionTokensByProductToken(
        session: ReadSession,
        productToken: Token<PRODUCT>,
    ): Set<Token<PRODUCT_OPTION>> {
        return session.createYawnProjectedCriteria(DbBackendProductOptionTable) { option ->
            addEq(option.productToken, productToken)
            project(option.token)
        }.set()
    }

    fun findProductAndOptionTokensByProductTokens(
        session: ReadSession,
        brandToken: Token<BRAND>,
        productTokens: Collection<Token<PRODUCT>>,
    ): List<Pair<Token<PRODUCT>, Token<PRODUCT_OPTION>>> {
        return session.createYawnProjectedCriteria(DbBackendProductOptionTable) { option ->
            addEq(option.brandToken, brandToken)
            addIn(option.productToken, productTokens)
            project(YawnProjections.pair(option.productToken, option.token))
        }.list()
    }

    fun findProductOptionTokensByTaxonomyTypeTokens(
        session: ReadSession,
        taxonomyTypeTokens: Collection<Token<TAXONOMY_TYPE>>,
    ): Set<Token<PRODUCT_OPTION>> {
        if (taxonomyTypeTokens.isEmpty()) return setOf()
        return taxonomyTypeTokens.asSequence()
            .distinct()
            .chunked(100)
            .flatMap { chunk ->
                session.createYawnProjectedCriteria(DbBackendProductOptionTable) { option ->
                    val products = join(option.product)
                    addIn(products.taxonomyTypeToken, chunk)
                    project(option.token)
                }.list()
            }
            .toSet()
    }

    fun findSeasonalProductTokensByBrandTokenForRetailer(
        session: ReadSession,
        brandToken: Token<BRAND>,
        start: DateTime,
        end: DateTime,
        maxResults: Int,
        taxonomyTypeTokens: Set<Token<TAXONOMY_TYPE>>,
        excludeProductToken: Token<PRODUCT>?,
    ): List<Token<PRODUCT>> {
        return session.createYawnProjectedCriteria(DbBackendProductOptionTable) { productOptions ->
            val products = join(productOptions.product)
            val taxonomyTypes = join(products.taxonomyType)
            addEq(products.brandToken, brandToken)
            addEq(products.orderability.isPreorderable, true)
            addEq(productOptions.states.lifecycleState, PUBLISHED)
            addEq(productOptions.states.state, FOR_SALE)
            addEq(productOptions.orderability.orderabilityType, PREORDER)
            add(YawnQueryCriterion(SeasonalShipDateWithinRange(start, end)))
            addIn(taxonomyTypes.token, taxonomyTypeTokens)
            if (excludeProductToken != null) {
                addNotEq(productOptions.productToken, excludeProductToken)
            }
            orderDesc(products.createdAt)
            project(
                ProductTokenAndCreatedAtProjection.create(
                    productToken = productOptions.productToken,
                    createdAt = products.createdAt,
                ),
            )
        }.distinct().maxResults(maxResults).list().map { it.productToken }
    }

    @YawnProjection
    data class ProductOptionAndOrderabilityData(
        val productOptionToken: Token<PRODUCT_OPTION>,
        val orderability: DbBackendProductOptionOrderabilityData,
        val brandToken: Token<BRAND>,
    )
}

@YawnProjection
internal data class ProductTokenAndCreatedAt(
    val productToken: Token<PRODUCT>,
    val createdAt: DateTime,
)

@YawnProjection
internal data class ProductOptionCount(
    val productToken: Token<PRODUCT>,
    val productOptionCount: Long,
)

private class SeasonalShipDateWithinRange(
    private val start: DateTime,
    private val end: DateTime,
) : YawnQueryRestriction<DbBackendProductOption> {
    override fun compile(context: YawnCompilationContext): Criterion = Restrictions.sqlRestriction(
        // TIMESTAMPADD is portable across MySQL and H2; date_add(... INTERVAL ... DAY) is MySQL-only.
        "timestampadd(DAY, {alias}.expected_ship_window_days, {alias}.expected_ship_date) BETWEEN ? and ?",
        arrayOf(start.toDate(), end.toDate()),
        arrayOf(StandardBasicTypes.TIMESTAMP, StandardBasicTypes.TIMESTAMP),
    )
}
