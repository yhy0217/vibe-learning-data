package com.faire.catalogs.bulk_products.persistence.queries

import com.faire.catalogs.bulk_products.service.BrandCatalogPartitioner.Partition
import com.faire.catalogs.bulk_products.service.BrandCatalogPartitioner.PartitionBookmark
import com.faire.catalogs.bulk_products.service.BulkProductsExportGenerator.SortBy
import com.faire.catalogs.bulk_products.service.ExportProductFilters
import com.faire.catalogs.persistence.arrangement.entities.DbCatalogProductRelativePositionTable
import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.entities.DbCatalogProductOption
import com.faire.catalogs.persistence.entities.DbCatalogProductTable
import com.faire.catalogs.persistence.fulfillment.entities.DbCatalogProductOptionFulfillmentStrategy
import com.faire.catalogs.products.service.BrandProductCriteriaProvider
import com.faire.catalogs.products.service.InventoryCountSource
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.mapToSet
import com.faire.common.toDateTime
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.RowTransformer
import com.faire.persistence.TypedCriteria
import com.faire.persistence.castAs
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.product.fulfillment.FaireFulfillmentStrategies
import com.faire.proto.data.Product.LifecycleState
import com.faire.proto.data.Product.LifecycleState.SOFT_DELETED
import com.faire.proto.data.Product.LifecycleState.UNPUBLISHED
import com.faire.proto.product.BrandProductFilter
import com.faire.proto.product.BrandProductFilter.ProductViewColumn
import com.faire.proto.products.fulfillment.ProductOptionFulfillmentStrategy
import com.faire.yawn.YawnDef
import com.faire.yawn.query.YawnCompilationContext
import com.faire.yawn.query.YawnQueryCriterion
import com.faire.yawn.query.YawnQueryRestriction
import org.hibernate.criterion.Criterion
import org.hibernate.criterion.DetachedCriteria
import org.hibernate.criterion.Projections
import org.hibernate.criterion.Restrictions
import org.hibernate.criterion.Subqueries
import org.hibernate.type.StandardBasicTypes

private const val PRODUCT_ALIAS = "p"
private const val OPTION_ALIAS = "option"

/**
 * Queries behind the brand catalog XLSX export: sizing, partitioning and paging over the products that match an
 * [ExportProductFilters].
 *
 * The brand portal product filters come from [BrandProductCriteriaProvider], which joins non-deleted product options,
 * so rows are counted per option. When the export filters on inventory count, the provider matches the product tokens
 * it resolved up front instead of joining options, so rows are counted per product.
 */
internal object BrandCatalogExportQueries {
    /**
     * Unpublished preorder products whose ship window ended more than this many days ago are not exported.
     */
    const val DISCONTINUED_PRODUCTS_STALENESS_PERIOD = 90

    /**
     * Returns whether more than [limit] options in [optionStates] match, without reading past row [limit] + 1.
     * The inventory-count token lookup is not bounded.
     */
    fun hasMoreOptionsThan(
        session: ReadSession,
        exportFilters: ExportProductFilters,
        inventoryCountSource: InventoryCountSource,
        optionStates: Collection<LifecycleState>,
        limit: Int,
    ): Boolean {
        val criteria = exportCriteria(session, exportFilters, inventoryCountSource)
        if (exportFilters.hasInventoryCountFilters()) {
            criteria.defineAlias("$PRODUCT_ALIAS.options", OPTION_ALIAS)
        }
        return criteria
            .addIn("$OPTION_ALIAS.states.lifecycleState", optionStates.toList())
            .projectionProperty<Id<DbCatalogProduct>>("$PRODUCT_ALIAS.id")
            .offset(limit)
            .maxResults(1)
            .uniqueResult() != null
    }

    /**
     * Returns up to [maxResults] bookmarks, ordered by product name and id, skipping the first [offset] rows after
     * [after].
     */
    fun findBookmarksAfter(
        session: ReadSession,
        exportFilters: ExportProductFilters,
        inventoryCountSource: InventoryCountSource,
        after: PartitionBookmark?,
        offset: Int,
        maxResults: Int,
    ): List<PartitionBookmark> {
        val criteria = exportCriteria(session, exportFilters, inventoryCountSource)
        if (after != null) {
            criteria.add(afterRestriction(after, inclusive = false))
        }
        return criteria
            .orderAsc("$PRODUCT_ALIAS.name")
            .orderAsc("$PRODUCT_ALIAS.id")
            .allowOrderByIdForPagination()
            .bookmarkProjection()
            .offset(offset)
            .maxResults(maxResults)
            .list()
    }

    /**
     * Returns the last bookmark, by product name and id, before [before], or the last one overall.
     */
    fun findLastBookmarkBefore(
        session: ReadSession,
        exportFilters: ExportProductFilters,
        inventoryCountSource: InventoryCountSource,
        before: PartitionBookmark?,
    ): PartitionBookmark? {
        val criteria = exportCriteria(session, exportFilters, inventoryCountSource)
        if (before != null) {
            criteria.add(beforeRestriction(before, inclusive = false))
        }
        return criteria
            .orderDesc("$PRODUCT_ALIAS.name")
            .orderDesc("$PRODUCT_ALIAS.id")
            .allowOrderByIdForPagination()
            .bookmarkProjection()
            .maxResults(1)
            .uniqueResult()
    }

    /**
     * Returns one zero-indexed page of matching products, limited to [partition] when given.
     */
    fun findProducts(
        session: ReadSession,
        exportFilters: ExportProductFilters,
        inventoryCountSource: InventoryCountSource,
        partition: Partition?,
        sortBy: SortBy,
        pageNumber: Int,
        pageSize: Int,
    ): List<DbCatalogProduct> {
        val criteria = exportCriteria(session, exportFilters, inventoryCountSource)
        if (partition != null) {
            criteria.add(afterRestriction(partition.start, inclusive = true))
            criteria.add(beforeRestriction(partition.end, inclusive = true))
        }
        val matchingProductTokens = criteria
            .setProjection<Token<PRODUCT>>(Projections.distinct(Projections.property("$PRODUCT_ALIAS.token")))
            .detach()
        val offset = pageNumber * pageSize
        return when (sortBy) {
            SortBy.NAME_ASC -> session.createYawnCriteria(DbCatalogProductTable) { products ->
                addEq(products.brandToken, exportFilters.brandToken)
                add(YawnQueryCriterion(InSubqueryRestriction(products.token, matchingProductTokens)))
                orderAsc(products.name)
                orderDesc(products.createdAt)
            }
                .offset(offset)
                .maxResults(pageSize)
                .list()
            SortBy.PRODUCT_ARRANGEMENT -> findProductsInArrangement(
                session = session,
                brandToken = exportFilters.brandToken,
                matchingProductTokens = matchingProductTokens,
                offset = offset,
                pageSize = pageSize,
            )
        }
    }

    private fun findProductsInArrangement(
        session: ReadSession,
        brandToken: Token<BRAND>,
        matchingProductTokens: DetachedCriteria,
        offset: Int,
        pageSize: Int,
    ): List<DbCatalogProduct> {
        val positionedProductTokens = session.createYawnProjectedCriteria(
            DbCatalogProductRelativePositionTable,
        ) { positions ->
            addEq(positions.brandToken, brandToken)
            add(YawnQueryCriterion(InSubqueryRestriction(positions.productToken, matchingProductTokens)))
            orderAsc(positions.makerRelativePosition)
            orderAsc(positions.productToken)
            project(positions.productToken)
        }
            .offset(offset)
            .maxResults(pageSize)
            .list()
        val positionedProductsByToken = if (positionedProductTokens.isEmpty()) {
            mapOf()
        } else {
            session.createYawnCriteria(DbCatalogProductTable) { products ->
                addIn(products.token, positionedProductTokens)
            }.list().associateBy { it.token }
        }
        val positionedProducts = positionedProductTokens.mapNotNull { positionedProductsByToken[it] }
        if (positionedProducts.size == pageSize) return positionedProducts

        val positionedProductCount = session.createYawnCriteria(DbCatalogProductRelativePositionTable) { positions ->
            addEq(positions.brandToken, brandToken)
            add(YawnQueryCriterion(InSubqueryRestriction(positions.productToken, matchingProductTokens)))
        }.rowCount()
        val unpositionedProducts = session.createYawnCriteria(DbCatalogProductTable) { products ->
            addEq(products.brandToken, brandToken)
            add(YawnQueryCriterion(InSubqueryRestriction(products.token, matchingProductTokens)))
            addNotIn(
                products.token,
                createProjectedSubQuery(DbCatalogProductRelativePositionTable.forSubQuery()) { positions ->
                    addEq(positions.brandToken, brandToken)
                    project(positions.productToken)
                },
            )
            orderAsc(products.id)
        }
            .offset(maxOf(0, offset - positionedProductCount.toInt()))
            .maxResults(pageSize - positionedProducts.size)
            .list()
        return positionedProducts + unpositionedProducts
    }

    internal fun afterRestriction(bookmark: PartitionBookmark, inclusive: Boolean) = Restrictions.or(
        Restrictions.and(
            Restrictions.eq("$PRODUCT_ALIAS.name", bookmark.productName),
            if (inclusive) {
                Restrictions.ge("$PRODUCT_ALIAS.id", bookmark.productId)
            } else {
                Restrictions.gt("$PRODUCT_ALIAS.id", bookmark.productId)
            },
        ),
        Restrictions.gt("$PRODUCT_ALIAS.name", bookmark.productName),
    )

    internal fun beforeRestriction(bookmark: PartitionBookmark, inclusive: Boolean) = Restrictions.or(
        Restrictions.and(
            Restrictions.eq("$PRODUCT_ALIAS.name", bookmark.productName),
            if (inclusive) {
                Restrictions.le("$PRODUCT_ALIAS.id", bookmark.productId)
            } else {
                Restrictions.lt("$PRODUCT_ALIAS.id", bookmark.productId)
            },
        ),
        Restrictions.lt("$PRODUCT_ALIAS.name", bookmark.productName),
    )

    internal fun exportCriteria(
        session: ReadSession,
        exportFilters: ExportProductFilters,
        inventoryCountSource: InventoryCountSource,
    ): TypedCriteria<DbCatalogProduct> {
        val productFilters = exportFilters.productFilters
        val criteria = BrandProductCriteriaProvider.brandProductCriteria(
            session = session,
            brandToken = exportFilters.brandToken,
            productFilters = productFilters?.copy(
                productTypeFilters = listOf(),
                brandProductFilters = productFilters.brandProductFilters
                    .filter { it.productViewColumn != ProductViewColumn.FULFILLED_BY },
            ),
            inventoryCountSource = inventoryCountSource,
        )
        val fulfilledByFilters = productFilters?.brandProductFilters.orEmpty()
            .filter { it.productViewColumn == ProductViewColumn.FULFILLED_BY }
        if (fulfilledByFilters.isNotEmpty()) {
            criteria.addFulfilledByFilters(exportFilters.brandToken, fulfilledByFilters)
        }
        if (exportFilters.productState != null) {
            criteria.addEq("$PRODUCT_ALIAS.states.lifecycleState", exportFilters.productState)
        }
        if (exportFilters.productTokens != null) {
            criteria.addIn("$PRODUCT_ALIAS.token", exportFilters.productTokens)
        }
        if (exportFilters.includeUnpublished != true) {
            criteria.addOr(
                Restrictions.ne("$PRODUCT_ALIAS.states.lifecycleState", UNPUBLISHED),
                nonStalePreorderRestriction(exportFilters.currentTimeInMillis),
            )
        }
        return criteria
    }

    internal fun ExportProductFilters.hasInventoryCountFilters(): Boolean {
        return productFilters?.brandProductFilters.orEmpty()
            .any { filter ->
                filter.productViewColumn == ProductViewColumn.INVENTORY_COUNT ||
                    filter.productViewColumn == ProductViewColumn.AVAILABLE_INVENTORY_COUNT
            }
    }
}

/**
 * Matches products with at least one non-deleted option fulfilled by the requested parties. An option is fulfilled by
 * Faire only if it has an explicit FULFILLED_BY_FAIRE or FULFILLED_BY_FAIRE_MULTI_LOCATION strategy; otherwise the brand
 * fulfills it.
 */
private fun TypedCriteria<DbCatalogProduct>.addFulfilledByFilters(
    brandToken: Token<BRAND>,
    filters: List<BrandProductFilter>,
) {
    val strategies = filters.mapToSet { ProductOptionFulfillmentStrategy.valueOf(it.stringValue!!) }
    val matchFulfilledByFaire = ProductOptionFulfillmentStrategy.FULFILLED_BY_FAIRE in strategies
    val matchFulfilledByBrand = ProductOptionFulfillmentStrategy.FULFILLED_BY_BRAND in strategies
    if (!matchFulfilledByFaire && !matchFulfilledByBrand) return

    val fulfilledOptions = DetachedCriteria.forClass(DbCatalogProductOption::class.java, "fulfilledOption")
        .add(Restrictions.eq("fulfilledOption.brandToken", brandToken))
        .add(Restrictions.eqProperty("fulfilledOption.productToken", "$PRODUCT_ALIAS.token"))
        .add(Restrictions.ne("fulfilledOption.states.lifecycleState", SOFT_DELETED))
        .setProjection(Projections.property("fulfilledOption.id"))
    if (matchFulfilledByFaire != matchFulfilledByBrand) {
        val faireStrategies = DetachedCriteria.forClass(
            DbCatalogProductOptionFulfillmentStrategy::class.java,
            "optionStrategy",
        )
            .add(Restrictions.eqProperty("optionStrategy.productOptionToken", "fulfilledOption.token"))
            .add(Restrictions.`in`("optionStrategy.fulfillmentStrategy", FaireFulfillmentStrategies.ALL))
            .setProjection(Projections.property("optionStrategy.id"))
        fulfilledOptions.add(
            if (matchFulfilledByFaire) Subqueries.exists(faireStrategies) else Subqueries.notExists(faireStrategies),
        )
    }
    add(Subqueries.exists(fulfilledOptions))
}

/**
 * Keeps unpublished preorder products until [BrandCatalogExportQueries.DISCONTINUED_PRODUCTS_STALENESS_PERIOD] days
 * after their ship window ends.
 */
private fun nonStalePreorderRestriction(currentTimeMillis: Long) = Restrictions.sqlRestriction(
    "({alias}.expected_ship_date + ({alias}.expected_ship_window_days + " +
        "${BrandCatalogExportQueries.DISCONTINUED_PRODUCTS_STALENESS_PERIOD}) * INTERVAL '1 day') >= ?",
    currentTimeMillis.toDateTime().toDate(),
    StandardBasicTypes.TIMESTAMP,
)

private fun TypedCriteria<DbCatalogProduct>.bookmarkProjection(): TypedCriteria<PartitionBookmark> {
    return setProjection<PartitionBookmark>(
        Projections.projectionList()
            .add(Projections.property("$PRODUCT_ALIAS.name"))
            .add(Projections.property("$PRODUCT_ALIAS.id")),
    ).setResultTransformer(PartitionBookmarkTransformer)
}

private object PartitionBookmarkTransformer : RowTransformer {
    override fun transformTuple(tuple: Array<Any>, aliases: Array<String>): PartitionBookmark {
        return PartitionBookmark(
            productName = tuple[0] as String,
            productId = (tuple[1] as Id<*>).castAs(),
        )
    }
}

private class InSubqueryRestriction<SOURCE : Any>(
    private val column: YawnDef<SOURCE, *>.YawnColumnDef<*>,
    private val subquery: DetachedCriteria,
) : YawnQueryRestriction<SOURCE> {
    override fun compile(context: YawnCompilationContext): Criterion {
        return Subqueries.propertyIn(column.generatePath(context), subquery)
    }
}
