@file:TagProductArea(ProductArea.PRODUCTS_PLATFORM)

package com.faire.catalogs.persistence.queries

import com.faire.api.ApiException.Companion.notFound
import com.faire.catalogs.inventory.api.EffectiveOptionLifecycle
import com.faire.catalogs.inventory.api.InventoryProductOptionRef
import com.faire.catalogs.inventory.api.ProductOptionInventoryCriteria
import com.faire.catalogs.inventory.api.ProductOptionInventoryCriteria.ORDERABILITY_TYPE_PATH
import com.faire.catalogs.inventory.api.ProductOptionInventoryStatus
import com.faire.catalogs.persistence.entities.DbCatalogProductDormantStatus
import com.faire.catalogs.persistence.entities.DbCatalogProductOption
import com.faire.catalogs.persistence.entities.DbCatalogProductOptionTable
import com.faire.catalogs.persistence.entities.ProjectedInventoryProductOptionStates
import com.faire.catalogs.products.BRAND_INVENTORY_LIFECYCLE_STATES
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.runIf
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.CockroachDBRestrictions
import com.faire.persistence.EntityWithTokenIdQueriesImpl
import com.faire.persistence.ReadSession
import com.faire.persistence.ReadSession.Companion.BATCH_FETCH_CHUNK_SIZE
import com.faire.persistence.TypedCriteria
import com.faire.persistence.createCriteria
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.products.inventory.InventoryQuantity
import com.faire.proto.data.GetOptionInventoriesRequest.State.AVAILABILITY_IN_STOCK
import com.faire.proto.data.GetOptionInventoriesRequest.State.AVAILABILITY_OUT_OF_STOCK
import com.faire.proto.data.GetOptionInventoriesRequest.State.AVAILABILITY_UNPUBLISHED
import com.faire.proto.data.GetOptionInventoriesRequest.State.ORDERABILITY_PREORDER
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState
import com.faire.proto.data.Product.LifecycleState.SOFT_DELETED
import com.faire.proto.data.Product.State
import com.faire.proto.data.ProductOption
import com.faire.proto.data.RequestFilters.BooleanFilter
import com.faire.proto.data.SortOrder
import com.faire.yawn.pagination.Page
import com.faire.yawn.project.YawnProjection
import com.faire.yawn.project.YawnProjections
import com.faire.yawn.query.YawnQueryOrder
import org.hibernate.criterion.Criterion
import org.hibernate.criterion.DetachedCriteria
import org.hibernate.criterion.MatchMode
import org.hibernate.criterion.Order
import org.hibernate.criterion.Projections
import org.hibernate.criterion.Restrictions
import org.hibernate.criterion.Subqueries
import org.joda.time.DateTime

object ProductOptionQueries :
    EntityWithTokenIdQueriesImpl<DbCatalogProductOption, PRODUCT_OPTION>(DbCatalogProductOption::class.java) {
    const val INVENTORY_SIGNALS_ALIAS = "pois"

    /**
     * Returns the owning brand token for each requested product option found.
     */
    fun findBrandTokensByOptionTokens(
        session: ReadSession,
        productOptionTokens: Set<Token<PRODUCT_OPTION>>,
    ): Map<Token<PRODUCT_OPTION>, Token<BRAND>> {
        if (productOptionTokens.isEmpty()) return mapOf()
        return session.createYawnProjectedCriteria(DbCatalogProductOptionTable) { options ->
            addIn(options.token, productOptionTokens)
            project(
                ProductOptionQueries_OptionAndBrandTokenProjection.create(
                    optionToken = options.token,
                    brandToken = options.brandToken,
                ),
            )
        }.list().associate { it.optionToken to it.brandToken }
    }

    @YawnProjection
    internal data class OptionAndBrandToken(
        val optionToken: Token<PRODUCT_OPTION>,
        val brandToken: Token<BRAND>,
    )

    /**
     * Loads [InventoryProductOptionRef] without hydrating [DbCatalogProductOption] (avoids eager inventory-unit join).
     */
    fun findInventoryProductOptionRefsByTokens(
        session: ReadSession,
        tokens: Collection<Token<PRODUCT_OPTION>>,
    ): List<InventoryProductOptionRef> {
        if (tokens.isEmpty()) return listOf()

        val refsByToken = tokens.asSequence()
            .distinct()
            .chunked(BATCH_FETCH_CHUNK_SIZE) { chunk ->
                session.createYawnProjectedCriteria(DbCatalogProductOptionTable) { options ->
                    addIn(options.token, chunk)
                    project(
                        ProductOptionQueries_InventoryOptionRefRowProjection.create(
                            token = options.token,
                            productToken = options.productToken,
                            brandToken = options.brandToken,
                            state = options.states.state,
                            lifecycleState = options.states.lifecycleState,
                            backorderedUntilDate = options.states.backorderedUntilDate,
                        ),
                    )
                }.list()
            }
            .flatten()
            .associate { row ->
                row.token to InventoryProductOptionRef(
                    token = row.token,
                    productToken = row.productToken,
                    brandToken = row.brandToken,
                    states = ProjectedInventoryProductOptionStates(
                        state = row.state,
                        lifecycleState = row.lifecycleState,
                        backorderedUntilDate = row.backorderedUntilDate,
                    ),
                )
            }

        return tokens.mapNotNull { refsByToken[it] }
    }

    fun findInventoryProductOptionRefByToken(
        session: ReadSession,
        token: Token<PRODUCT_OPTION>,
    ): InventoryProductOptionRef {
        return findInventoryProductOptionRefsByTokens(session, listOf(token)).singleOrNull()
            ?: throw notFound(entityToken = token, message = "No CatalogProductOption found with token of $token")
    }

    fun findOptionTokensForProducts(
        session: ReadSession,
        productTokens: Collection<Token<PRODUCT>>,
    ): Map<Token<PRODUCT>, Set<Token<PRODUCT_OPTION>>> {
        if (productTokens.isEmpty()) return mapOf()
        return session.createYawnProjectedCriteria(DbCatalogProductOptionTable) { options ->
            addIn(options.productToken, productTokens)
            project(YawnProjections.pair(options.productToken, options.token))
        }
            .list()
            .groupBy(
                keySelector = { it.first },
                valueTransform = { it.second },
            )
            .mapValues { (_, tokens) -> tokens.toSet() }
    }

    /**
     * Returns all options for the requested products, including soft-deleted options needed for event replication.
     */
    fun findByProductTokens(
        session: ReadSession,
        productTokens: Collection<Token<PRODUCT>>,
    ): List<DbCatalogProductOption> {
        if (productTokens.isEmpty()) return listOf()
        return session.createYawnCriteria(DbCatalogProductOptionTable) { option ->
            addIn(option.productToken, productTokens)
        }.list()
    }

    fun findNonDeletedOptionTokensByProductToken(
        session: ReadSession,
        productToken: Token<PRODUCT>,
    ): List<Token<PRODUCT_OPTION>> {
        return session.createYawnProjectedCriteria(DbCatalogProductOptionTable) { options ->
            addEq(options.productToken, productToken)
            addNotEq(options.states.lifecycleState, SOFT_DELETED)
            project(options.token)
        }.list()
    }

    fun getPaginatedNonDeletedOptionTokensByBrandToken(
        session: ReadSession,
        brandToken: Token<BRAND>,
        page: Page,
    ): List<Token<PRODUCT_OPTION>> {
        return session.createYawnProjectedCriteria(DbCatalogProductOptionTable) { options ->
            addEq(options.brandToken, brandToken)
            addNotEq(options.states.lifecycleState, SOFT_DELETED)
            project(options.token)
        }.listPaginated(
            page = page,
            orders = listOf { YawnQueryOrder.asc(id) },
        )
    }

    /**
     * Resolves option tokens to their raw, brand-authored names with no localization applied, for
     * internal and admin surfaces (such as the MSRP appeal review page) that need to show the option
     * exactly as the brand entered it rather than a shopper-facing translation. Tokens with no
     * matching option are omitted so callers can render whatever was found.
     */
    fun findUntranslatedNamesByTokens(
        session: ReadSession,
        tokens: Collection<Token<PRODUCT_OPTION>>,
    ): Map<Token<PRODUCT_OPTION>, String> {
        if (tokens.isEmpty()) return mapOf()
        return session.createYawnProjectedCriteria(DbCatalogProductOptionTable) { options ->
            addIn(options.token, tokens)
            project(YawnProjections.pair(options.token, options.name))
        }.list().toMap()
    }

    fun brandOwnsAllProductOptions(
        session: ReadSession,
        brandToken: Token<BRAND>,
        productOptionTokens: Collection<Token<PRODUCT_OPTION>>,
    ): Boolean {
        val distinctProductOptionTokens = productOptionTokens.toSet()
        val ownedCount = distinctProductOptionTokens.asSequence()
            .chunked(BATCH_FETCH_CHUNK_SIZE) { chunk ->
                session.createYawnCriteria(DbCatalogProductOptionTable) { productOptions ->
                    addEq(productOptions.brandToken, brandToken)
                    addIn(productOptions.token, chunk)
                }.rowCount()
            }
            .sum()

        return ownedCount == distinctProductOptionTokens.size.toLong()
    }

    fun order(sortOrder: SortOrder, property: String): Order {
        return when (sortOrder) {
            SortOrder.ASC -> Order.asc(property)
            SortOrder.DESC, SortOrder.SORT_ORDER_UNKNOWN -> Order.desc(property)
        }
    }

    fun orderIgnoreCase(sortOrder: SortOrder, property: String): Order {
        return order(sortOrder, property).ignoreCase()
    }

    fun TypedCriteria<DbCatalogProductOption>.applyTextQueryFilter(
        query: String?,
        productAlias: String,
    ): TypedCriteria<DbCatalogProductOption> {
        if (query == null) return this

        return addOr(
            CockroachDBRestrictions.caseInsensitiveLike("name", query, matchMode = MatchMode.ANYWHERE),
            CockroachDBRestrictions.caseInsensitiveLike("$productAlias.name", query, matchMode = MatchMode.ANYWHERE),
            CockroachDBRestrictions.caseInsensitiveLike("brandCode", query, matchMode = MatchMode.ANYWHERE),
        )
    }

    /** Requires the caller to have created a `productOptionCombinedAvailableUnits` alias named [inventoryUnitsAlias]. */
    fun TypedCriteria<DbCatalogProductOption>.applyRecentlyOutOfStockFilter(
        inventoryUnitsAlias: String,
        becameUnpurchasableAfter: DateTime,
    ): TypedCriteria<DbCatalogProductOption> {
        return this
            .addOr(
                Restrictions.eq(ORDERABILITY_TYPE_PATH, ProductOption.OrderabilityType.IMMEDIATE),
                Restrictions.and(
                    Restrictions.eq(ORDERABILITY_TYPE_PATH, ProductOption.OrderabilityType.PREORDER),
                    Restrictions.le("$inventoryUnitsAlias._availableUnits", InventoryQuantity.Quantity.Zero),
                ),
            )
            .createAlias("productOptionPurchasabilityTracking", "popt")
            .addGe("popt.lastBecameUnpurchasableAt", becameUnpurchasableAfter)
    }

    /**
     * Options with a persisted LOW_STOCK signal, excluding chip-ineligible products: only PUBLISHED,
     * FOR_SALE, non-continue-selling, non-preorderable products surface LOW_STOCK (see
     * `DbCatalogProduct.isLowStockSignalSuppressed` in catalogs-products-purchasability) so tab rows,
     * the tab count, and the per-option badge stay consistent.
     * Requires the caller to have created a `product` alias named [productAlias].
     */
    fun TypedCriteria<DbCatalogProductOption>.applyLowStockFilter(
        productAlias: String,
    ): TypedCriteria<DbCatalogProductOption> {
        return this
            .createAlias("inventorySignals", INVENTORY_SIGNALS_ALIAS)
            .addEq("$INVENTORY_SIGNALS_ALIAS.inventoryStatus", ProductOptionInventoryStatus.LOW_STOCK)
            .addEq("$productAlias.states.lifecycleState", LifecycleState.PUBLISHED)
            .addEq("$productAlias.states.state", Product.State.FOR_SALE)
            .addEq("$productAlias.brandAvailability.allowSalesWhenOutOfStock", false)
            .addEq("$productAlias.orderability.isPreorderable", false)
    }

    fun getProductOptionByTokenAndLifecycleStates(
        session: ReadSession,
        productOptionToken: Token<PRODUCT_OPTION>,
        lifecycleStates: Set<LifecycleState>,
    ): DbCatalogProductOption? {
        return session.createYawnCriteria(DbCatalogProductOptionTable) { productOption ->
            addEq(productOption.token, productOptionToken)
            addIn(productOption.states.lifecycleState, lifecycleStates)
        }.uniqueResult()
    }

    fun getCountsByAvailability(
        session: ReadSession,
        brandToken: Token<BRAND>,
        query: String?,
        optionLifecycleStates: Set<LifecycleState>?,
        shouldExcludePreorderFromAvailabilityCounts: Boolean,
        shouldCountUnpublishedInItsOwnBucket: Boolean,
        expandProductLifecycleFilter: Boolean = false,
    ): Map<String, Long> {
        return computeAvailabilityCounts(
            counts = queryAvailabilityCounts(
                session = session,
                brandToken = brandToken,
                query = query,
                optionLifecycleStates = optionLifecycleStates,
                expandProductLifecycleFilter = expandProductLifecycleFilter,
                restrictToDormantEligibleProducts = false,
            ),
            shouldExcludePreorderFromAvailabilityCounts = shouldExcludePreorderFromAvailabilityCounts,
            shouldCountUnpublishedInItsOwnBucket = shouldCountUnpublishedInItsOwnBucket,
        )
    }

    /**
     * Count of dormant product options for the brand inventory page's `LOW_ACTIVITY_PRODUCTS` tab badge
     * (`low activity` is the client-facing display name for this bucket): options in the out-of-stock
     * bucket whose parent product is dormant-eligible.
     *
     * This bucket MUST stay an exact subset of the emitted `AVAILABILITY_OUT_OF_STOCK` count, so it re-runs the
     * same grouped projection as [getCountsByAvailability] with the dormant-eligibility restriction added and
     * reads the out-of-stock bucket back out of the shared [computeAvailabilityCounts] fold, which decides the
     * bucket in Kotlin rather than in SQL.
     *
     * The restriction is on `isDormantEligible`, not the composed `dormant` attribute: the composed attribute
     * folds in live purchasability, which would cancel out against out-of-stock.
     */
    fun getDormantProductsCount(
        session: ReadSession,
        brandToken: Token<BRAND>,
        query: String?,
        optionLifecycleStates: Set<LifecycleState>?,
        shouldExcludePreorderFromAvailabilityCounts: Boolean,
        shouldCountUnpublishedInItsOwnBucket: Boolean,
        expandProductLifecycleFilter: Boolean,
        applyDelistedProductsFilter: TypedCriteria<DbCatalogProductOption>.(productAlias: String) ->
        TypedCriteria<DbCatalogProductOption>,
    ): Long {
        return computeAvailabilityCounts(
            counts = queryAvailabilityCounts(
                session = session,
                brandToken = brandToken,
                query = query,
                optionLifecycleStates = optionLifecycleStates,
                expandProductLifecycleFilter = expandProductLifecycleFilter,
                restrictToDormantEligibleProducts = true,
                applyDelistedProductsFilter = applyDelistedProductsFilter,
            ),
            shouldExcludePreorderFromAvailabilityCounts = shouldExcludePreorderFromAvailabilityCounts,
            shouldCountUnpublishedInItsOwnBucket = shouldCountUnpublishedInItsOwnBucket,
        ).getValue(AVAILABILITY_OUT_OF_STOCK.toString())
    }

    private fun queryAvailabilityCounts(
        session: ReadSession,
        brandToken: Token<BRAND>,
        query: String?,
        optionLifecycleStates: Set<LifecycleState>?,
        expandProductLifecycleFilter: Boolean,
        restrictToDormantEligibleProducts: Boolean,
        applyDelistedProductsFilter: TypedCriteria<DbCatalogProductOption>.(productAlias: String) ->
        TypedCriteria<DbCatalogProductOption> = { this },
    ): List<AvailabilityCount> {
        class ProductOptionByBrandAvailabilityCount {
            lateinit var brandAvailability: Product.BrandAvailability
            var orderabilityType: ProductOption.OrderabilityType? = null
            lateinit var optionLifecycleState: LifecycleState
            lateinit var productLifecycleState: LifecycleState
            var count: Long = 0
        }

        val productAlias = "p"
        return session.createCriteria<DbCatalogProductOption>()
            .applyInventoryCountFilters(
                brandToken = brandToken,
                query = query,
                optionLifecycleStates = optionLifecycleStates,
                expandProductLifecycleFilter = expandProductLifecycleFilter,
                productAlias = productAlias,
            )
            .runIf(restrictToDormantEligibleProducts) { add(dormantEligibleProductCriterion(productAlias)) }
            .applyDelistedProductsFilter(productAlias)
            .setMappedProjection<ProductOptionByBrandAvailabilityCount>(
                Projections.projectionList()
                    .add(Projections.groupProperty("brandAvailability"), "brandAvailability")
                    .add(Projections.groupProperty(ORDERABILITY_TYPE_PATH), "orderabilityType")
                    .add(Projections.groupProperty("states.lifecycleState"), "optionLifecycleState")
                    .add(Projections.groupProperty("$productAlias.states.lifecycleState"), "productLifecycleState")
                    .add(Projections.countDistinct("id"), "count"),
            )
            .list()
            .map {
                AvailabilityCount(
                    brandAvailability = it.brandAvailability,
                    orderabilityType = it.orderabilityType,
                    optionLifecycleState = it.optionLifecycleState,
                    productLifecycleState = it.productLifecycleState,
                    count = it.count,
                )
            }
    }

    /** Requires the caller to have created a `product` alias named [productAlias]. */
    fun TypedCriteria<DbCatalogProductOption>.applyDormantProductsFilter(
        filter: BooleanFilter,
        productAlias: String,
        isPreorderItsOwnBucket: Boolean,
        isUnpublishedItsOwnBucket: Boolean,
    ): TypedCriteria<DbCatalogProductOption> {
        fun dormantCriterion(): Criterion = dormantProductOptionCriterion(
            productAlias = productAlias,
            isPreorderItsOwnBucket = isPreorderItsOwnBucket,
            isUnpublishedItsOwnBucket = isUnpublishedItsOwnBucket,
        )
        return when (filter) {
            BooleanFilter.ALL, BooleanFilter.BOOLEAN_FILTER_UNKNOWN -> this
            BooleanFilter.ONLY_TRUE -> add(dormantCriterion())
            BooleanFilter.ONLY_FALSE -> add(Restrictions.not(dormantCriterion()))
        }
    }

    /**
     * The bucketing half of this predicate mirrors [computeAvailabilityCounts] rather than testing
     * `brandAvailability` alone, so a row lands in the same bucket here as it does in the counts. Without that
     * mirror the preorder and unpublished tabs would lose rows whose badges are untouched.
     *
     * This is a mirror of the *bucketing* only. The two query populations still differ — the list query also
     * applies the `filterBy`, `state`, and effective-lifecycle filters that the count query does not — so the
     * selected rows are not row-for-row the counted ones.
     *
     * Requires the caller to have created a `product` alias named [productAlias].
     */
    private fun dormantProductOptionCriterion(
        productAlias: String,
        isPreorderItsOwnBucket: Boolean,
        isUnpublishedItsOwnBucket: Boolean,
    ): Criterion {
        return Restrictions.conjunction()
            .add(Restrictions.eq("brandAvailability", Product.BrandAvailability.OUT_OF_STOCK))
            .add(dormantEligibleProductCriterion(productAlias))
            .runIf(isPreorderItsOwnBucket) { add(ProductOptionInventoryCriteria.notPreorderOrderabilityCriterion()) }
            .runIf(isUnpublishedItsOwnBucket) {
                add(
                    Restrictions.not(
                        ProductOptionInventoryCriteria.effectiveOptionLifecycleCriterion(
                            targets = setOf(LifecycleState.UNPUBLISHED),
                            productLifecycleStatePath = "$productAlias.states.lifecycleState",
                        ),
                    ),
                )
            }
    }

    /**
     * Keeps only options whose parent product has a synced dormant-eligible row. Products with no
     * `product_dormant_statuses` row have not been computed yet and are not eligible.
     *
     * `product_dormant_statuses` is keyed by `product_token`, so this correlated exists is a primary-key
     * point lookup and needs no brand narrowing (unlike `filterDelistedProducts`).
     * Requires the caller to have created a `product` alias named [productAlias].
     */
    private fun dormantEligibleProductCriterion(productAlias: String): Criterion {
        val dormantStatusAlias = "pds"
        return Subqueries.exists(
            DetachedCriteria.forClass(DbCatalogProductDormantStatus::class.java, dormantStatusAlias)
                .add(Restrictions.eqProperty("$dormantStatusAlias.token", "$productAlias.token"))
                .add(Restrictions.eq("$dormantStatusAlias.isDormantEligible", true))
                .setProjection(Projections.id()),
        )
    }

    /**
     * Shared filters for the brand inventory tab-count queries. Mirrors the list query: when
     * [expandProductLifecycleFilter] is enabled and an option lifecycle outside
     * BRAND_INVENTORY_LIFECYCLE_STATES is requested (e.g. DRAFT, SOFT_DELETED), expand the parent
     * product lifecycle filter so options under products in those states are counted.
     */
    private fun TypedCriteria<DbCatalogProductOption>.applyInventoryCountFilters(
        brandToken: Token<BRAND>,
        query: String?,
        optionLifecycleStates: Set<LifecycleState>?,
        expandProductLifecycleFilter: Boolean,
        productAlias: String,
    ): TypedCriteria<DbCatalogProductOption> {
        val normalizedOptionLifecycleStates =
            optionLifecycleStates ?: LifecycleState.BRAND_INVENTORY_LIFECYCLE_STATES
        val productLifecycleStatesAllowed: Set<LifecycleState> = if (expandProductLifecycleFilter) {
            LifecycleState.BRAND_INVENTORY_LIFECYCLE_STATES + normalizedOptionLifecycleStates
        } else {
            LifecycleState.BRAND_INVENTORY_LIFECYCLE_STATES
        }
        return createAlias("product", productAlias)
            .addEq("brandToken", brandToken)
            .addIn("$productAlias.states.lifecycleState", productLifecycleStatesAllowed)
            .addIn("states.lifecycleState", normalizedOptionLifecycleStates)
            .applyTextQueryFilter(query, productAlias)
    }

    /**
     * Count of LOW_STOCK options for the brand inventory page's tab badge. Mirrors the LOW_STOCK tab
     * rows: [applyInventoryCountFilters] + [applyLowStockFilter] + the caller-supplied delisted-product
     * filter. The delisted predicate (`filterDelistedProducts`) lives in the `catalogs-products` module,
     * which this persistence module cannot depend on, so the fetcher injects it via [applyDelistedProductsFilter]
     * to keep the count, the tab filter, and the Products-Search endpoint on the same predicate.
     */
    fun getLowStockCount(
        session: ReadSession,
        brandToken: Token<BRAND>,
        query: String?,
        optionLifecycleStates: Set<LifecycleState>?,
        expandProductLifecycleFilter: Boolean,
        applyDelistedProductsFilter: TypedCriteria<DbCatalogProductOption>.(productAlias: String) ->
        TypedCriteria<DbCatalogProductOption>,
    ): Long {
        val productAlias = "p"
        return session.createCriteria<DbCatalogProductOption>()
            .applyInventoryCountFilters(
                brandToken = brandToken,
                query = query,
                optionLifecycleStates = optionLifecycleStates,
                expandProductLifecycleFilter = expandProductLifecycleFilter,
                productAlias = productAlias,
            )
            .applyLowStockFilter(productAlias)
            .applyDelistedProductsFilter(productAlias)
            .rowCount()
    }

    fun getTokensByBrandCodes(
        session: ReadSession,
        brandToken: Token<BRAND>,
        brandCodes: Collection<String>,
    ): Map<String, List<Token<PRODUCT_OPTION>>> {
        return brandCodes.asSequence()
            .chunked(100) { chunk ->
                session.createYawnProjectedCriteria(DbCatalogProductOptionTable) { options ->
                    addEq(options.brandToken, brandToken)
                    addNotEq(options.states.lifecycleState, SOFT_DELETED)
                    addIn(options.brandCode, chunk)
                    project(YawnProjections.pair(options.brandCode, options.token))
                }
                    .list()
            }
            .flatten()
            .groupBy(keySelector = { it.first!! }, valueTransform = { it.second })
    }

    /**
     * Returns the published, for-sale products of [brandToken] that have a published, for-sale option with each of
     * [brandCodes], keyed by brand code. A brand code with no such option is absent from the returned map.
     */
    fun findPublishedForSaleProductTokensByBrandCodes(
        session: ReadSession,
        brandToken: Token<BRAND>,
        brandCodes: Collection<String>,
    ): Map<String, Set<Token<PRODUCT>>> {
        return brandCodes.asSequence()
            .chunked(maxNumbersOfTokensPerQuery()) { chunk ->
                session.createYawnProjectedCriteria(DbCatalogProductOptionTable) { options ->
                    val products = join(options.product)
                    addEq(options.brandToken, brandToken)
                    addIn(options.brandCode, chunk)
                    addEq(options.states.lifecycleState, LifecycleState.PUBLISHED)
                    addEq(options.states.state, State.FOR_SALE)
                    addEq(products.states.lifecycleState, LifecycleState.PUBLISHED)
                    addEq(products.states.state, State.FOR_SALE)
                    project(YawnProjections.pair(options.brandCode, options.productToken))
                }
                    .list()
            }
            .flatten()
            .groupBy(keySelector = { it.first!! }, valueTransform = { it.second })
            .mapValues { (_, productTokens) -> productTokens.toSet() }
    }

    internal data class AvailabilityCount(
        val brandAvailability: Product.BrandAvailability,
        val orderabilityType: ProductOption.OrderabilityType?,
        val optionLifecycleState: LifecycleState,
        val productLifecycleState: LifecycleState,
        val count: Long,
    )

    /**
     * Folds the grouped availability rows into the brand inventory tab buckets. The buckets stay disjoint
     * under both modes, so the All tab — which sums them — remains a correct total across the
     * PUBLISHED/UNPUBLISHED rows this query returns by default.
     *
     * Rows whose effective lifecycle is neither PUBLISHED nor UNPUBLISHED (only reachable when the caller
     * passes `optionLifecycleStates` outside `BRAND_INVENTORY_LIFECYCLE_STATES`) keep their pre-existing
     * placement in the availability buckets, which already differs from what the paged list query returns.
     */
    internal fun computeAvailabilityCounts(
        counts: List<AvailabilityCount>,
        shouldExcludePreorderFromAvailabilityCounts: Boolean,
        shouldCountUnpublishedInItsOwnBucket: Boolean,
    ): Map<String, Long> {
        val availabilityCounts = counts.asSequence()
            .runIf(shouldCountUnpublishedInItsOwnBucket) {
                filterNot { count ->
                    EffectiveOptionLifecycle.of(
                        productLifecycleState = count.productLifecycleState,
                        optionLifecycleState = count.optionLifecycleState,
                    ) == LifecycleState.UNPUBLISHED
                }
            }

        val availabilityInStockCount = if (shouldExcludePreorderFromAvailabilityCounts) {
            availabilityCounts
                .filter { count ->
                    count.brandAvailability == Product.BrandAvailability.IN_STOCK &&
                        count.orderabilityType != ProductOption.OrderabilityType.PREORDER
                }
                .sumOf { it.count }
        } else {
            availabilityCounts
                .filter { it.brandAvailability == Product.BrandAvailability.IN_STOCK }
                .sumOf { it.count }
        }
        val availabilityPreorderCount = if (shouldExcludePreorderFromAvailabilityCounts) {
            availabilityCounts
                .filter { it.orderabilityType == ProductOption.OrderabilityType.PREORDER }
                .sumOf { it.count }
        } else {
            0L
        }
        val availabilityOutOfStockCount = if (shouldExcludePreorderFromAvailabilityCounts) {
            availabilityCounts
                .filter { count ->
                    count.brandAvailability == Product.BrandAvailability.OUT_OF_STOCK &&
                        count.orderabilityType != ProductOption.OrderabilityType.PREORDER
                }
                .sumOf { it.count }
        } else {
            availabilityCounts
                .filter { it.brandAvailability == Product.BrandAvailability.OUT_OF_STOCK }
                .sumOf { it.count }
        }
        val unpublishedCount = if (shouldCountUnpublishedInItsOwnBucket) {
            counts.asSequence()
                .filter { count ->
                    EffectiveOptionLifecycle.of(
                        productLifecycleState = count.productLifecycleState,
                        optionLifecycleState = count.optionLifecycleState,
                    ) == LifecycleState.UNPUBLISHED
                }
                .sumOf { it.count }
        } else {
            0L
        }

        return buildMap {
            put(AVAILABILITY_IN_STOCK.toString(), availabilityInStockCount)
            put(ORDERABILITY_PREORDER.toString(), availabilityPreorderCount)
            put(AVAILABILITY_OUT_OF_STOCK.toString(), availabilityOutOfStockCount)
            if (shouldCountUnpublishedInItsOwnBucket) {
                put(AVAILABILITY_UNPUBLISHED.toString(), unpublishedCount)
            }
        }
    }

    @YawnProjection
    internal data class InventoryOptionRefRow(
        val token: Token<PRODUCT_OPTION>,
        val productToken: Token<PRODUCT>,
        val brandToken: Token<BRAND>,
        val state: State,
        val lifecycleState: LifecycleState,
        val backorderedUntilDate: DateTime?,
    )
}
