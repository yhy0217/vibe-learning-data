package com.faire.layout.persistence

import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.common.toSnakeCase
import com.faire.persistence.EntityWithTokenQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.proto.data.CategoryTreeNodeMetadata.CategoryGroup
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.Product.State.FOR_SALE
import com.faire.yawn.YawnTableDef
import com.faire.yawn.criteria.builder.EntityYawnQueryBuilder
import com.faire.yawn.project.YawnProjection
import com.faire.yawn.project.YawnProjections
import com.faire.yawn.query.YawnCompilationContext
import com.faire.yawn.query.YawnLockMode
import com.faire.yawn.query.YawnQueryCriterion
import com.faire.yawn.query.YawnQueryRestriction
import org.hibernate.criterion.Criterion
import org.hibernate.criterion.Restrictions
import org.hibernate.type.StandardBasicTypes
import org.joda.time.DateTime

internal object ProductsQueries : EntityWithTokenQueries<DbProduct, PRODUCT>(DbProduct::class.java) {
    fun singleOrNullByTokenForUpdate(session: ReadSession, token: Token<PRODUCT>): DbProduct? {
        return session.createYawnCriteria(DbProductTable) { products ->
            addEq(products.token, token)
        }.setLockMode(YawnLockMode.PESSIMISTIC_WRITE)
            .uniqueResult()
    }

    fun getProductTokensInCategoryGroups(
        session: ReadSession,
        productTokens: Set<Token<PRODUCT>>,
        categoryGroups: Set<CategoryGroup>,
    ): Set<Token<PRODUCT>> {
        return session.createYawnProjectedCriteria(DbCategoryTreeNodeProductTable) { row ->
            val categoryTreeNodes = join(row.categoryTreeNode)
            val categoryTreeNodeMetadata = join(categoryTreeNodes.categoryTreeNodeMetadata)
            addIn(row.cid.productToken, productTokens)
            addEq(row.deleted, false)
            addIn(categoryTreeNodeMetadata.categoryGroup, categoryGroups)

            project(row.cid.productToken)
        }.distinct().set()
    }

    fun getPreorderDateCountsForBrand(
        session: ReadSession,
        brandToken: Token<BRAND>,
        apparelTaxonomyTypeTokens: Set<Token<TAXONOMY_TYPE>>,
        sinceDate: DateTime,
    ): List<PreorderDateCount> {
        return apparelTaxonomyTypeTokens.chunked(100).flatMap { taxonomyTypeTokensChunk ->
            session.createActivePreorderableProductCriteria()
                .applyFilter { row ->
                    addEq(row.brandToken, brandToken)
                    addGe(row.createdAt, sinceDate)
                    addIn(row.taxonomyTypeToken, taxonomyTypeTokensChunk)

                    addIsNotNull(row.expectedShipDate)
                    addIsNotNull(row.expectedShipWindowDays)
                }.applyProjection { row ->
                    project(
                        ProductsQueries_PreorderDateCountProjectionProjection.create(
                            expectedShipDate = YawnProjections.groupBy(row.expectedShipDate),
                            expectedShipWindowDays = YawnProjections.groupBy(row.expectedShipWindowDays),
                            productCount = YawnProjections.count(row.token),
                        ),
                    )
                }.list().map { projection ->
                    // TODO(luan): see if Yawn could make the !! unnecessary because of the addIsNotNull() above
                    PreorderDateCount().apply {
                        expectedShipDate = projection.expectedShipDate!!
                        expectedShipWindowDays = projection.expectedShipWindowDays!!
                        productCount = projection.productCount
                    }
                }
        }
    }

    // port of backend ProductOptionQueries.findSeasonalProductTokensByBrandTokenForRetailer
    fun getPreorderableProductsForBrandBySeason(
        session: ReadSession,
        brandToken: Token<BRAND>,
        start: DateTime,
        end: DateTime,
        maxResults: Int,
        apparelTaxonomyTypeTokens: Set<Token<TAXONOMY_TYPE>>,
        excludeProductToken: Token<PRODUCT>?,
    ): List<Token<PRODUCT>> {
        return session.createActivePreorderableProductCriteria()
            .applyFilter { row ->
                addEq(row.brandToken, brandToken)
                addIn(row.taxonomyTypeToken, apparelTaxonomyTypeTokens)

                addIsNotNull(row.expectedShipDate)
                addIsNotNull(row.expectedShipWindowDays)
                add(
                    YawnQueryCriterion(
                        ExpectedShipDateBetween(
                            start = start,
                            end = end,
                            expectedShipDateColumn = row.expectedShipDate,
                            expectedShipWindowDaysColumn = row.expectedShipWindowDays,
                        ),
                    ),
                )

                excludeProductToken?.let { excludeToken ->
                    addNotIn(row.token, setOf(excludeToken))
                }

                orderDesc(row.createdAt)
            }.applyProjection { project(it.token) }
            .maxResults(maxResults).list()
    }

    @YawnProjection
    data class PreorderDateCountProjection(
        val expectedShipDate: DateTime?,
        val expectedShipWindowDays: Int?,
        val productCount: Long,
    )

    @YawnProjection
    data class ProductWithBrandDataProjection(
        val productToken: Token<PRODUCT>,
        val brandToken: Token<BRAND>,
        val brandName: String,
    )

    fun findRecentPublishedBrandProductTokens(
        session: ReadSession,
        brandToken: Token<BRAND>,
        createdAt: DateTime? = null,
        maxResult: Int,
        excludedProductTokens: Set<Token<PRODUCT>> = setOf(),
    ): List<Token<PRODUCT>> {
        return session.createYawnProjectedCriteria(DbProductTable) { row ->
            addEq(row.brandToken, brandToken)
            addEq(row.lifecycleState, PUBLISHED)
            addEq(row.state, FOR_SALE)
            val brand = join(row.brand)
            addEq(brand.active, true)
            if (excludedProductTokens.isNotEmpty()) {
                addNotIn(row.token, excludedProductTokens)
            }
            createdAt?.let { addGt(row.createdAt, it) }
            orderDesc(row.createdAt)
            project(row.token)
        }.maxResults(maxResult).list()
    }

    /**
     * The distinct, non-null `madeInCountry` of the brand's products that are published and for sale.
     *
     * Published and for sale means `lifecycleState == PUBLISHED && state == FOR_SALE`. It deliberately does not filter
     * on the brand being active.
     */
    fun getMadeInCountriesForBrand(session: ReadSession, brandToken: Token<BRAND>): Set<Country> {
        return session.createYawnProjectedCriteria(DbProductTable) { row ->
            addEq(row.brandToken, brandToken)
            addIsNotNull(row.madeInCountry)
            addEq(row.lifecycleState, PUBLISHED)
            addEq(row.state, FOR_SALE)

            project(row.madeInCountry)
        }.distinct().set().asSequence().filterNotNull().toSet()
    }

    /**
     * Get brand tokens for the given product tokens
     */
    fun getBrandTokensByProductTokens(
        session: ReadSession,
        productTokens: Set<Token<PRODUCT>>,
    ): Map<Token<PRODUCT>, Token<BRAND>> {
        if (productTokens.isEmpty()) return mapOf()

        return productTokens.chunked(2000).flatMap { productTokensChunk ->
            session.createYawnProjectedCriteria(DbProductTable) { row ->
                addIn(row.token, productTokensChunk)
                project(YawnProjections.pair(row.token, row.brandToken))
            }.list()
        }.toMap()
    }

    // Loads lifecycle + taxonomy type per product; products absent from the result are not replicated locally.
    fun getCollectionItemFilterDataByTokens(
        session: ReadSession,
        productTokens: Set<Token<PRODUCT>>,
    ): List<ProductCollectionItemFilterData> {
        if (productTokens.isEmpty()) return listOf()

        return productTokens.chunked(2000).flatMap { productTokensChunk ->
            session.createYawnProjectedCriteria(DbProductTable) { row ->
                addIn(row.token, productTokensChunk)
                project(
                    ProductsQueries_ProductCollectionItemFilterDataProjection.create(
                        productToken = row.token,
                        lifecycleState = row.lifecycleState,
                        taxonomyTypeToken = row.taxonomyTypeToken,
                    ),
                )
            }.list()
        }
    }

    /**
     * Preorderable and immediately-orderable option counts for a product, or null when the product has no
     * replicated counts row. Mirrors the `productOrderabilityCounts` the monolith reads off its `Product` proto,
     * which `LayoutProduct` does not carry.
     */
    fun getOrderabilityCounts(session: ReadSession, productToken: Token<PRODUCT>): ProductOrderabilityCounts? {
        return session.createYawnProjectedCriteria(DbLayoutProductOrderabilityCountsTable) { row ->
            addEq(row.productToken, productToken)
            project(
                ProductsQueries_ProductOrderabilityCountsProjection.create(
                    preorderableOptionsCount = row.preorderableOptionsCount,
                    immediatelyOrderableOptionsCount = row.immediatelyOrderableOptionsCount,
                ),
            )
        }.uniqueResult()
    }

    fun getOrderabilityCountsByTokens(
        session: ReadSession,
        productTokens: Set<Token<PRODUCT>>,
    ): Map<Token<PRODUCT>, ProductOrderabilityCounts> {
        if (productTokens.isEmpty()) return mapOf()

        return productTokens.chunked(2000).flatMap { productTokensChunk ->
            session.createYawnProjectedCriteria(DbLayoutProductOrderabilityCountsTable) { row ->
                addIn(row.productToken, productTokensChunk)
                project(
                    ProductsQueries_ProductOrderabilityCountsByTokenProjection.create(
                        productToken = row.productToken,
                        preorderableOptionsCount = row.preorderableOptionsCount,
                        immediatelyOrderableOptionsCount = row.immediatelyOrderableOptionsCount,
                    ),
                )
            }.list()
        }.associate { row ->
            row.productToken to ProductOrderabilityCounts(
                preorderableOptionsCount = row.preorderableOptionsCount,
                immediatelyOrderableOptionsCount = row.immediatelyOrderableOptionsCount,
            )
        }
    }

    // Immediately-orderable option count per product; products absent from the map have none (preorder-only).
    fun getImmediatelyOrderableOptionCountsByTokens(
        session: ReadSession,
        productTokens: Set<Token<PRODUCT>>,
    ): Map<Token<PRODUCT>, Long> {
        return getOrderabilityCountsByTokens(session, productTokens)
            .mapValues { (_, counts) -> counts.immediatelyOrderableOptionsCount }
    }

    @YawnProjection
    data class ProductOrderabilityCounts(
        val preorderableOptionsCount: Long,
        val immediatelyOrderableOptionsCount: Long,
    )

    @YawnProjection
    data class ProductOrderabilityCountsByToken(
        val productToken: Token<PRODUCT>,
        val preorderableOptionsCount: Long,
        val immediatelyOrderableOptionsCount: Long,
    )

    @YawnProjection
    data class ProductCollectionItemFilterData(
        val productToken: Token<PRODUCT>,
        val lifecycleState: Product.LifecycleState,
        val taxonomyTypeToken: Token<TAXONOMY_TYPE>?,
    )
}

internal class ExpectedShipDateBetween(
    private val start: DateTime,
    private val end: DateTime,
    private val expectedShipDateColumn: YawnTableDef<DbProduct, DbProduct>.ColumnDef<DateTime?>,
    private val expectedShipWindowDaysColumn: YawnTableDef<DbProduct, DbProduct>.ColumnDef<Int?>,
) : YawnQueryRestriction<DbProduct> {
    override fun compile(context: YawnCompilationContext): Criterion = Restrictions.sqlRestriction(
        "${expectedShipDateColumn.toSnakeCase(context)} + " +
            "(${expectedShipWindowDaysColumn.toSnakeCase(context)} * interval '1 day') BETWEEN ? AND ?",
        arrayOf(start.toDate(), end.toDate()),
        arrayOf(StandardBasicTypes.TIMESTAMP, StandardBasicTypes.TIMESTAMP),
    )

    private fun YawnTableDef<DbProduct, DbProduct>.ColumnDef<*>.toSnakeCase(context: YawnCompilationContext): String {
        val propertyName = generatePath(context).substringAfterLast('.')
        return propertyName.toSnakeCase()
    }
}

private fun ReadSession.createActivePreorderableProductCriteria():
    EntityYawnQueryBuilder<DbProduct, DbProductTableDefType> {
    return createYawnCriteria(DbProductTable) { row ->
        addEq(row.lifecycleState, PUBLISHED)
        addEq(row.state, FOR_SALE)
        addEq(row.preorderable, true)
    }
}
