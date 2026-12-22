package com.faire.catalogs.inventory.service

import com.faire.api.ApiException.Companion.unauthorized
import com.faire.api.requireRequest
import com.faire.catalogs.inventory.api.InventoryLocationReader
import com.faire.catalogs.inventory.api.InventoryQuantitiesByLocationReader
import com.faire.catalogs.inventory.api.InventoryQuantityReader
import com.faire.catalogs.inventory.api.LocationInventoryQuantities
import com.faire.catalogs.inventory.api.ProductOptionInventoryCriteria
import com.faire.catalogs.inventory.api.ProductOptionInventoryCriteria.ORDERABILITY_TYPE_PATH
import com.faire.catalogs.inventory.api.ProductOptionInventoryQueryableFetcher
import com.faire.catalogs.inventory.api.ProductOptionInventoryQueryableFetcher.Companion.INVENTORY_UNIT_SORT_BY_VALUES
import com.faire.catalogs.inventory.api.ProductOptionInventoryStatus
import com.faire.catalogs.inventory.api.quantitiesByInventoryLocationToken
import com.faire.catalogs.inventory.settings.CatalogsInventorySetting.BRAND_INVENTORY_PREORDER_TAB_ENABLED_260408
import com.faire.catalogs.inventory.settings.CatalogsInventorySetting.BRAND_INVENTORY_RETURN_DRAFT_OPTIONS_260421
import com.faire.catalogs.inventory.settings.CatalogsInventorySetting.BRAND_INVENTORY_UNPUBLISHED_TAB_ENABLED_260820
import com.faire.catalogs.persistence.entities.DbCatalogProductOption
import com.faire.catalogs.persistence.queries.ProductOptionInventorySignalsQueries
import com.faire.catalogs.persistence.queries.ProductOptionQueries
import com.faire.catalogs.persistence.queries.ProductOptionQueries.INVENTORY_SIGNALS_ALIAS
import com.faire.catalogs.persistence.queries.ProductOptionQueries.applyDormantProductsFilter
import com.faire.catalogs.persistence.queries.ProductOptionQueries.applyLowStockFilter
import com.faire.catalogs.persistence.queries.ProductOptionQueries.applyRecentlyOutOfStockFilter
import com.faire.catalogs.persistence.queries.ProductOptionQueries.applyTextQueryFilter
import com.faire.catalogs.persistence.replicated.entities.DbCatalogImage.Companion.asServiceEntity
import com.faire.catalogs.products.BRAND_INVENTORY_LIFECYCLE_STATES
import com.faire.catalogs.products.persistence.queries.filterDelistedProducts
import com.faire.catalogs.products.settings.CatalogsProductsSetting.ENABLE_PRODUCT_OPTION_DORMANT_STATUS_260819
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.INVENTORY_LOCATION
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.applyIf
import com.faire.common.applyIfNotNull
import com.faire.common.mapNotNullValues
import com.faire.common.toToken
import com.faire.core.cache.WireAdapter
import com.faire.core.session.CurrentUser
import com.faire.core.time.Clock
import com.faire.localization.LocaleKey
import com.faire.localization.StringTranslator
import com.faire.persistence.QueryResultWithTotalCount
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.TypedCriteria
import com.faire.persistence.accessReplicatedAsNotNull
import com.faire.persistence.createCriteria
import com.faire.products.inventory.InventoryQuantity
import com.faire.proto.data.GetOptionInventoriesRequest.FilterBy
import com.faire.proto.data.GetOptionInventoriesRequest.SortBy
import com.faire.proto.data.GetOptionInventoriesRequest.State
import com.faire.proto.data.GetOptionInventoriesResponse
import com.faire.proto.data.InventoryLocation
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductOptionInventoryQuantities
import com.faire.proto.data.RequestFilters.BooleanFilter
import com.faire.proto.data.SortOrder
import com.faire.settings.FulfilledByFaireSetting.ENABLE_FBF_MULTI_LOCATION_261026
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScoped
import org.hibernate.FetchMode
import org.hibernate.NullPrecedence
import org.hibernate.criterion.Order
import org.hibernate.criterion.Restrictions
import org.hibernate.sql.JoinType
import com.faire.proto.product.ProductInventoryStatus as ProductInventoryStatusProto

@Singleton
internal class CatalogsProductOptionInventoryQueryableFetcher @Inject constructor(
    @CurrentUser private val localeKeyProvider: ActionScoped<LocaleKey>,
    private val stringTranslator: StringTranslator,
    private val transactor: Transactor,
    private val wireAdapter: WireAdapter,
    private val eventSubscriptionCounter: EventSubscriptionCounter,
    private val clock: Clock,
    private val settings: Settings,
    private val inventoryQuantityReader: InventoryQuantityReader,
    private val inventoryQuantitiesByLocationReader: InventoryQuantitiesByLocationReader,
    private val inventoryLocationReader: InventoryLocationReader,
) : ProductOptionInventoryQueryableFetcher {
    override fun getProductOptions(
        brandToken: Token<BRAND>,
        pageNumber: Long,
        pageSize: Long,
        sortOrder: SortOrder,
        sortBy: SortBy,
        filterBy: FilterBy,
        state: State?,
        query: String?,
        optionLifecycleStates: Set<LifecycleState>?,
        effectiveLifecycleState: LifecycleState?,
        dormantProductsFilter: BooleanFilter,
    ): ProductOptionInventoryQueryableFetcher.GetProductOptionsResult {
        return transactor.callPrimaryReadOnly { session ->
            val isPreorderTabEnabledForBrand = settings.get(brandToken, BRAND_INVENTORY_PREORDER_TAB_ENABLED_260408)
            val isReturnDraftOptionsEnabled = settings.get(brandToken, BRAND_INVENTORY_RETURN_DRAFT_OPTIONS_260421)
            val isUnpublishedTabEnabledForBrand =
                settings.getAndRecordAssignment(brandToken, BRAND_INVENTORY_UNPUBLISHED_TAB_ENABLED_260820)
            val isDormantProductsCountEnabledForBrand =
                settings.getAndRecordAssignment(brandToken, ENABLE_PRODUCT_OPTION_DORMANT_STATUS_260819)
            val resolvedDormantProductsFilter = DormantProductsFilterResolver.resolveFilter(
                isDormantEligibilityAvailableForBrand = isDormantProductsCountEnabledForBrand,
                requestedFilter = dormantProductsFilter,
            )
            val dormantProductsRowFilter = DormantProductsFilterResolver.resolveRowFilter(
                filter = resolvedDormantProductsFilter,
                state = state,
                isPreorderItsOwnBucket = isPreorderTabEnabledForBrand,
                isUnpublishedItsOwnBucket = isUnpublishedTabEnabledForBrand,
            )

            // When the feature flag is off, ignore `optionLifecycleStates` entirely, restricting returned
            // options and their parent products to BRAND_INVENTORY_LIFECYCLE_STATES.
            val effectiveOptionLifecycleStates = optionLifecycleStates?.takeIf { isReturnDraftOptionsEnabled }

            val resolvedEffectiveLifecycleState = if (isUnpublishedTabEnabledForBrand) {
                ProductOptionInventoryQueryableFetcher.resolveEffectiveLifecycleState(
                    state = state,
                    requestedEffectiveLifecycleState = effectiveLifecycleState,
                    optionLifecycleStates = effectiveOptionLifecycleStates,
                )
            } else {
                effectiveLifecycleState
            }

            val isMultiLocationEnabled = settings.get(brandToken, ENABLE_FBF_MULTI_LOCATION_261026)
            val inventoryLocations = if (isMultiLocationEnabled) {
                inventoryLocationReader.getInventoryLocationsInSession(
                    session = session,
                    brandToken = brandToken,
                    managedBy = null,
                )
            } else {
                listOf()
            }
            val onHandSortLocationManagedBy = when (sortBy) {
                SortBy.ON_HAND_UNITS -> InventoryLocation.ManagedBy.BRAND
                SortBy.FAIRE_ON_HAND_UNITS -> InventoryLocation.ManagedBy.FAIRE
                SortBy.NAME,
                SortBy.AVAILABLE_UNITS,
                SortBy.SKU,
                SortBy.COMMITTED_UNITS,
                SortBy.RETAILER_REQUESTS,
                SortBy.GMV_180D,
                SortBy.EFFECTIVE_LIFECYCLE_STATE,
                SortBy.AVAILABILITY,
                -> null
            }
            val onHandSortLocationToken = onHandSortLocationManagedBy
                ?.let { managedBy -> inventoryLocations.firstOrNull { it.managedBy == managedBy } }
                ?.inventoryLocationToken
                ?.toToken<INVENTORY_LOCATION>()

            val productOptionResults = findByBrandForInventory(
                session = session,
                brandToken = brandToken,
                pageNumber = pageNumber,
                pageSize = pageSize,
                sortOrder = sortOrder,
                sortBy = sortBy,
                filterBy = filterBy,
                state = state,
                query = query,
                optionLifecycleStates = effectiveOptionLifecycleStates,
                effectiveLifecycleState = resolvedEffectiveLifecycleState,
                isPreorderTabEnabledForBrand = isPreorderTabEnabledForBrand,
                isUnpublishedTabEnabledForBrand = isUnpublishedTabEnabledForBrand,
                dormantProductsFilter = dormantProductsRowFilter,
                onHandSortLocationToken = onHandSortLocationToken,
            )

            val productOptionTokens = productOptionResults.results.map { it.token }
            val inventoryStatusByToken = ProductOptionInventorySignalsQueries
                .findByTokens(session, productOptionTokens)
                .associate { it.token to it.inventoryStatus }
            val outOfStockSubscriptionCounts = eventSubscriptionCounter.getBackInStockCounts(productOptionTokens)
            val quantitiesByOption = inventoryQuantityReader.getQuantitiesInSession(
                session = session,
                productOptionTokens = productOptionTokens.toSet(),
            )
            val quantitiesByLocation = if (isMultiLocationEnabled) {
                inventoryQuantitiesByLocationReader.getQuantitiesByLocationInSession(
                    session = session,
                    brandToken = brandToken,
                    productOptionTokens = productOptionTokens.toSet(),
                )
            } else {
                listOf()
            }

            val totalCountsByAvailability = ProductOptionQueries.getCountsByAvailability(
                session = session,
                brandToken = brandToken,
                query = query,
                optionLifecycleStates = effectiveOptionLifecycleStates,
                expandProductLifecycleFilter = isReturnDraftOptionsEnabled,
                shouldExcludePreorderFromAvailabilityCounts = isPreorderTabEnabledForBrand,
                shouldCountUnpublishedInItsOwnBucket = isUnpublishedTabEnabledForBrand,
            )
            val lowStockCount = ProductOptionQueries.getLowStockCount(
                session = session,
                brandToken = brandToken,
                query = query,
                optionLifecycleStates = effectiveOptionLifecycleStates,
                expandProductLifecycleFilter = isReturnDraftOptionsEnabled,
            ) { productAlias -> filterDelistedProducts(session, productAlias) }
            val dormantProductsCount = if (isDormantProductsCountEnabledForBrand) {
                ProductOptionQueries.getDormantProductsCount(
                    session = session,
                    brandToken = brandToken,
                    query = query,
                    optionLifecycleStates = effectiveOptionLifecycleStates,
                    expandProductLifecycleFilter = isReturnDraftOptionsEnabled,
                    shouldExcludePreorderFromAvailabilityCounts = isPreorderTabEnabledForBrand,
                    shouldCountUnpublishedInItsOwnBucket = isUnpublishedTabEnabledForBrand,
                ) { productAlias -> filterDelistedProducts(session, productAlias) }
            } else {
                null
            }

            val inventoryTabCounts = InventoryTabCountsResolver.resolveInventoryTabCounts(
                availabilityCounts = totalCountsByAvailability,
                lowStockCount = lowStockCount,
                dormantProductsCount = dormantProductsCount,
                dormantProductsFilter = resolvedDormantProductsFilter,
            )

            ProductOptionInventoryQueryableFetcher.GetProductOptionsResult(
                inventoryOptions = productOptionResults.results.map { dbProductOption ->
                    val optionQuantities = quantitiesByOption[dbProductOption.token]
                    val onHand = optionQuantities?.onHand ?: InventoryQuantity.Untracked
                    val committed = optionQuantities?.committed ?: InventoryQuantity.Quantity.Zero
                    val available = optionQuantities?.available ?: InventoryQuantity.Untracked
                    buildProductOptionForInventory(
                        session = session,
                        dbProductOption = dbProductOption,
                        outOfStockSubscriptionCount = outOfStockSubscriptionCounts[dbProductOption.token] ?: 0,
                        inventoryStatusByToken = inventoryStatusByToken,
                        onHandQuantity = onHand,
                        committedQuantity = committed,
                        availableQuantity = available,
                        quantitiesByLocation = quantitiesByLocation,
                    )
                },
                totalResults = productOptionResults.totalCount,
                totalResultsByAvailability = inventoryTabCounts.countsByTab,
                totalResultsByAvailabilitySum = inventoryTabCounts.availabilitySum,
                inventoryLocations = inventoryLocations,
            )
        }
    }

    override fun getForProductOptionTokens(
        session: ReadSession,
        brandToken: Token<BRAND>,
        productOptionTokens: Set<Token<PRODUCT_OPTION>>,
    ): Map<Token<PRODUCT_OPTION>, ProductOptionInventoryQuantities> {
        if (!ProductOptionQueries.brandOwnsAllProductOptions(session, brandToken, productOptionTokens)) {
            throw unauthorized()
        }

        val quantitiesByOption = inventoryQuantityReader.getQuantitiesInSession(session, productOptionTokens)
        return quantitiesByOption.mapValues { (_, quantities) ->
            ProductOptionInventoryQuantities(
                onHandQuantity = quantities.onHand.toProto(),
                committedQuantity = quantities.committed.toProto(),
                availableQuantity = quantities.available.toProto(),
            )
        }
    }

    override fun getForProductOptionSkus(
        brandToken: Token<BRAND>,
        skus: Set<String>,
    ): Map<String, ProductOptionInventoryQuantities> {
        val skusToProductOptionTokens = transactor.callPrimaryReadOnly { session ->
            ProductOptionQueries.getTokensByBrandCodes(session, brandToken, skus)
        }

        val skusMatchingMultipleOptions = skusToProductOptionTokens.filter { it.value.size > 1 }
        requireRequest(skusMatchingMultipleOptions.isEmpty()) {
            "Skus match multiple product variations: ${skusMatchingMultipleOptions.keys.joinToString(",")}"
        }

        val productOptionTokensToInventories = transactor.callPrimaryReadOnly { session ->
            getForProductOptionTokens(
                session = session,
                brandToken = brandToken,
                productOptionTokens = skusToProductOptionTokens.values.flatten().toSet(),
            )
        }

        return skusToProductOptionTokens.mapNotNullValues { productOptionTokensToInventories[it.second.single()] }
    }

    private fun buildProductOptionForInventory(
        session: ReadSession,
        dbProductOption: DbCatalogProductOption,
        outOfStockSubscriptionCount: Long,
        inventoryStatusByToken: Map<Token<PRODUCT_OPTION>, ProductOptionInventoryStatus>,
        onHandQuantity: InventoryQuantity,
        committedQuantity: InventoryQuantity.Quantity,
        availableQuantity: InventoryQuantity,
        quantitiesByLocation: List<LocationInventoryQuantities>,
    ): GetOptionInventoriesResponse.InventoryProductOption {
        val dbProduct = dbProductOption.product.accessReplicatedAsNotNull()
        val effectiveOptionLifecycleState = InventoryProductOptionForInventoryWire.effectiveOptionLifecycleState(
            productLifecycleState = dbProduct.states.lifecycleState,
            optionLifecycleState = dbProductOption.states.lifecycleState,
        )
        val signalStatus = inventoryStatusByToken[dbProductOption.token]?.takeUnless { status ->
            status == ProductOptionInventoryStatus.LOW_STOCK && dbProduct.isLowStockSignalSuppressed()
        }
        return GetOptionInventoriesResponse.InventoryProductOption(
            token = dbProductOption.token.id,
            name = dbProductOption.getNameForLocale(localeKeyProvider.get())
                ?: stringTranslator.get("products.default_option.name"),
            brandCode = dbProductOption.brandCode,
            image = dbProductOption.getBestImageToDisplay()?.let { wireAdapter.toWire(it.asServiceEntity()) },
            availableUnits = availableQuantity.asNullableLong,
            onHandQuantity = onHandQuantity.toProto(),
            committedQuantity = committedQuantity.toProto(),
            availableQuantity = availableQuantity.toProto(),
            productToken = dbProduct.token.id,
            productName = dbProduct.getNameForLocale(localeKeyProvider.get()),
            allowSalesWhenOutOfStock = dbProduct.brandAvailability.allowSalesWhenOutOfStock,
            minInStockLevel = dbProduct.orderability.minimumInStockLevel.quantity,
            brandAvailability = dbProductOption.brandAvailability,
            backInStockSubscriptionCount = outOfStockSubscriptionCount,
            lifecycleState = dbProductOption.states.lifecycleState,
            effectiveLifecycleState = effectiveOptionLifecycleState,
            orderabilityType = dbProductOption.orderability.orderabilityType,
            backorderedUntilDate = dbProductOption.states.backorderedUntilDate?.millis,
            expectedShipDate = dbProductOption.orderability.expectedShipDate?.millis,
            inventoryStatus = signalStatus?.toProto(),
            quantitiesByInventoryLocationToken = quantitiesByLocation
                .quantitiesByInventoryLocationToken(dbProductOption.token)
                .mapKeys { it.key.id },
        )
    }

    private fun findByBrandForInventory(
        session: ReadSession,
        brandToken: Token<BRAND>,
        pageNumber: Long,
        pageSize: Long,
        sortOrder: SortOrder,
        sortBy: SortBy,
        filterBy: FilterBy,
        state: State?,
        query: String?,
        optionLifecycleStates: Set<LifecycleState>?,
        effectiveLifecycleState: LifecycleState?,
        isPreorderTabEnabledForBrand: Boolean,
        isUnpublishedTabEnabledForBrand: Boolean,
        dormantProductsFilter: BooleanFilter,
        onHandSortLocationToken: Token<INVENTORY_LOCATION>?,
    ): QueryResultWithTotalCount<DbCatalogProductOption> {
        val productAlias = "p"
        val combinedInventoryUnitsAlias = "iu"
        val onHandSortLocationInventoryUnitsAlias = "liu"
        val eventSubscriptionMetricsAlias = "cesm"
        val productOptionGmvAlias = "pog"

        val nameOrders = listOf(
            ProductOptionQueries.orderIgnoreCase(sortOrder, "$productAlias.name"),
            ProductOptionQueries.orderIgnoreCase(sortOrder, "name"),
        )
        val primaryOrders = when (sortBy) {
            SortBy.NAME -> nameOrders
            SortBy.SKU -> listOf(ProductOptionQueries.orderIgnoreCase(sortOrder, "brandCode"))
            SortBy.ON_HAND_UNITS -> listOf(
                untrackedAsLargestOrder(
                    sortOrder = sortOrder,
                    property = if (onHandSortLocationToken == null) {
                        "$combinedInventoryUnitsAlias._replicatedOnHandUnits"
                    } else {
                        "$onHandSortLocationInventoryUnitsAlias._replicatedOnHandUnits"
                    },
                ),
            )
            SortBy.FAIRE_ON_HAND_UNITS -> listOfNotNull(
                onHandSortLocationToken?.let {
                    ProductOptionQueries.order(
                        sortOrder = sortOrder,
                        property = "$onHandSortLocationInventoryUnitsAlias._replicatedOnHandUnits",
                    )
                },
            )
            SortBy.COMMITTED_UNITS -> listOf(
                ProductOptionQueries.order(
                    sortOrder = sortOrder,
                    property = "$combinedInventoryUnitsAlias._replicatedCommittedUnits",
                ),
            )
            SortBy.AVAILABLE_UNITS -> listOf(
                untrackedAsLargestOrder(
                    sortOrder = sortOrder,
                    property = "$combinedInventoryUnitsAlias._availableUnits",
                ),
            )
            SortBy.RETAILER_REQUESTS -> listOf(
                ProductOptionQueries.order(
                    sortOrder = sortOrder,
                    property = "$eventSubscriptionMetricsAlias.backInStockSubscriptionsCount",
                ),
            )
            SortBy.GMV_180D -> listOf(
                ProductOptionQueries.order(
                    sortOrder = sortOrder,
                    property = "$productOptionGmvAlias.last180DGmv",
                ),
            )
            SortBy.EFFECTIVE_LIFECYCLE_STATE -> listOf(
                EffectiveLifecycleStateOrder(
                    sortOrder = sortOrder,
                    optionLifecycleProperty = "states.lifecycleState",
                    productLifecycleProperty = "$productAlias.states.lifecycleState",
                ),
            )
            SortBy.AVAILABILITY -> availabilityOrders(sortOrder = sortOrder, productAlias = productAlias) + nameOrders
        }

        // Appending `id`, the unique auto-increment column already used as `listWithTotalResults`' unique column,
        // guarantees deterministic pagination when the user-selected sort column contains ties.
        val orders = primaryOrders + ProductOptionQueries.order(SortOrder.ASC, "id")

        // The parent product lifecycle filter normally pins to BRAND_INVENTORY_LIFECYCLE_STATES (PUBLISHED,
        // UNPUBLISHED). When the caller asks for option lifecycle states outside that set (e.g. DRAFT,
        // SOFT_DELETED), expand the parent product filter to include those states so options under matching
        // products become visible — but ONLY for availability-style state filters that actually honor
        // `optionLifecycleStates`. OUT_OF_STOCK, the one mode that already implies a lifecycle,
        // must keep the historical parent filter, otherwise published options under e.g. DRAFT parent products
        // would leak in and serialize with `state = null` (since their effective lifecycle state would be DRAFT).
        // Effective-lifecycle reconciliation in `applyInventoryStateFilter` still prevents an option from
        // appearing more "live" than its parent product.
        val productLifecycleStatesAllowed: Set<LifecycleState> =
            if (ProductOptionInventoryQueryableFetcher.stateUsesOptionLifecycleStatesOverride(state)) {
                LifecycleState.BRAND_INVENTORY_LIFECYCLE_STATES + optionLifecycleStates.orEmpty()
            } else {
                LifecycleState.BRAND_INVENTORY_LIFECYCLE_STATES
            }

        return session.createCriteria<DbCatalogProductOption>("po")
            .createAlias("product", productAlias)
            // Eagerly join these tables to reduce the number of round trips to the db
            .fetchMode("product", FetchMode.JOIN)
            .fetchMode("variations", FetchMode.JOIN)
            .fetchMode("product_option_image_joins", FetchMode.JOIN)
            .applyIf(sortBy in INVENTORY_UNIT_SORT_BY_VALUES || filterBy == FilterBy.RECENTLY_OUT_OF_STOCK) {
                createAlias("productOptionCombinedAvailableUnits", combinedInventoryUnitsAlias)
            }
            .applyIfNotNull(onHandSortLocationToken) { locationToken ->
                createAlias(
                    associationPath = "$combinedInventoryUnitsAlias._locationInventory",
                    alias = onHandSortLocationInventoryUnitsAlias,
                    joinType = JoinType.LEFT_OUTER_JOIN,
                    criterion = Restrictions.eq(
                        "$onHandSortLocationInventoryUnitsAlias.inventoryLocationToken",
                        locationToken,
                    ),
                )
            }
            .addEq("brandToken", brandToken)
            .addIn("$productAlias.states.lifecycleState", productLifecycleStatesAllowed)
            .applyIf(sortBy == SortBy.RETAILER_REQUESTS) {
                createAlias(
                    associationPath = "catalogsEventSubscriptionsMetric",
                    alias = eventSubscriptionMetricsAlias,
                    joinType = JoinType.LEFT_OUTER_JOIN,
                )
            }
            .applyIf(sortBy == SortBy.AVAILABILITY && filterBy != FilterBy.LOW_STOCK) {
                createAlias(
                    associationPath = "inventorySignals",
                    alias = INVENTORY_SIGNALS_ALIAS,
                    joinType = JoinType.LEFT_OUTER_JOIN,
                )
            }
            .applyIf(sortBy == SortBy.GMV_180D) {
                createAlias(
                    associationPath = "productOptionGmv",
                    alias = productOptionGmvAlias,
                    joinType = JoinType.LEFT_OUTER_JOIN,
                )
            }
            .applyIf(filterBy == FilterBy.RECENTLY_OUT_OF_STOCK) {
                val fourteenDaysAgo = clock.currentDateTime().minusDays(14).withTimeAtStartOfDay()
                applyRecentlyOutOfStockFilter(
                    inventoryUnitsAlias = combinedInventoryUnitsAlias,
                    becameUnpurchasableAfter = fourteenDaysAgo,
                )
            }
            .applyIf(filterBy == FilterBy.LOW_STOCK) {
                applyLowStockFilter(productAlias)
            }
            .applyInventoryStateFilter(
                state = state,
                isPreorderTabEnabled = isPreorderTabEnabledForBrand,
                productLifecycleStatePath = "$productAlias.states.lifecycleState",
                optionLifecycleStates = optionLifecycleStates,
                effectiveLifecycleState = effectiveLifecycleState,
            )
            .applyTextQueryFilter(query, productAlias)
            .filterDelistedProducts(session, productAlias)
            .applyDormantProductsFilter(
                filter = dormantProductsFilter,
                productAlias = productAlias,
                isPreorderItsOwnBucket = isPreorderTabEnabledForBrand,
                isUnpublishedItsOwnBucket = isUnpublishedTabEnabledForBrand,
            )
            .listWithTotalResults(
                pageNumber = pageNumber.toInt(),
                pageSize = pageSize.toInt(),
                orders = orders,
            )
    }

    companion object {
        /**
         * [InventoryQuantity.Untracked] is stored as `NULL` and shown as "Unlimited", so it sorts above every
         * tracked quantity: last when ascending, first when descending.
         */
        private fun untrackedAsLargestOrder(sortOrder: SortOrder, property: String): Order {
            val order = ProductOptionQueries.order(sortOrder = sortOrder, property = property)
            return order.nulls(if (order.isAscending) NullPrecedence.LAST else NullPrecedence.FIRST)
        }

        /**
         * Groups rows by Availability badge, least available first when ascending.
         * Relies on enum names sorting A to Z in rank order, which AvailabilitySortEnumNamesTest pins.
         */
        private fun availabilityOrders(sortOrder: SortOrder, productAlias: String): List<Order> {
            val reversedSortOrder = if (sortOrder == SortOrder.ASC) SortOrder.DESC else SortOrder.ASC
            val inventoryStatusOrder = ProductOptionQueries.order(
                sortOrder = reversedSortOrder,
                property = "$INVENTORY_SIGNALS_ALIAS.inventoryStatus",
            )
            return listOf(
                ProductOptionQueries.order(sortOrder = reversedSortOrder, property = "brandAvailability"),
                ProductOptionQueries.order(
                    sortOrder = sortOrder,
                    property = "$productAlias.brandAvailability.allowSalesWhenOutOfStock",
                ),
                inventoryStatusOrder.nulls(
                    if (inventoryStatusOrder.isAscending) NullPrecedence.FIRST else NullPrecedence.LAST,
                ),
            )
        }

        private fun TypedCriteria<DbCatalogProductOption>.filterNotPreorderOrderabilityType():
            TypedCriteria<DbCatalogProductOption> {
            return add(ProductOptionInventoryCriteria.notPreorderOrderabilityCriterion())
        }

        /**
         * Lifecycle-related filters use the **effective** option lifecycle: an option is treated as published
         * only when both the option row and the parent product (joined at [productLifecycleStatePath], e.g.
         * `"p.states.lifecycleState"`) are published. This matches
         * [com.faire.catalogs.inventory.service.InventoryProductOptionForInventoryWire.effectiveOptionLifecycleState].
         *
         * When [optionLifecycleStates] is provided, availability-style `state` filters
         * ([State.AVAILABILITY_IN_STOCK], [State.AVAILABILITY_OUT_OF_STOCK], [State.ORDERABILITY_PREORDER], and
         * `null` / All) constrain the **raw** option-row `states.lifecycleState` to that set. [State.OUT_OF_STOCK],
         * the one mode that already implies a lifecycle, ignores [optionLifecycleStates] because its semantics
         * conflict.
         *
         * [effectiveLifecycleState], when set, independently constrains via option+parent lifecycle pairs.
         * On availability-style filters the two request fields are ANDed when both are present. [State.OUT_OF_STOCK]
         * treats [effectiveLifecycleState] as a further restriction of its fixed effective target set (a conflict
         * yields no rows).
         *
         */
        fun TypedCriteria<DbCatalogProductOption>.applyInventoryStateFilter(
            state: State?,
            isPreorderTabEnabled: Boolean,
            productLifecycleStatePath: String,
            optionLifecycleStates: Set<LifecycleState>? = null,
            effectiveLifecycleState: LifecycleState? = null,
        ): TypedCriteria<DbCatalogProductOption> {
            val allowedOptionLifecycleStates =
                optionLifecycleStates ?: LifecycleState.BRAND_INVENTORY_LIFECYCLE_STATES
            val isAvailabilityStyleStateFilter = ProductOptionInventoryQueryableFetcher.stateUsesOptionLifecycleStatesOverride(state)

            fun TypedCriteria<DbCatalogProductOption>.excludePublishedUnderUnpublishedParent(
                targets: Set<LifecycleState>,
            ): TypedCriteria<DbCatalogProductOption> {
                return addIn("states.lifecycleState", targets)
                    .add(
                        Restrictions.not(
                            Restrictions.and(
                                Restrictions.eq("states.lifecycleState", LifecycleState.PUBLISHED),
                                Restrictions.eq(productLifecycleStatePath, LifecycleState.UNPUBLISHED),
                            ),
                        ),
                    )
            }

            fun TypedCriteria<DbCatalogProductOption>.applyExactEffectiveLifecyclePairs(
                targets: Set<LifecycleState>,
            ): TypedCriteria<DbCatalogProductOption> {
                return add(ProductOptionInventoryCriteria.effectiveOptionLifecycleCriterion(targets, productLifecycleStatePath))
            }

            fun TypedCriteria<DbCatalogProductOption>.applyEffectiveLifecycleTargets(
                branchTargets: Set<LifecycleState>,
            ): TypedCriteria<DbCatalogProductOption> {
                var criteria = this
                if (isAvailabilityStyleStateFilter && optionLifecycleStates != null) {
                    criteria = criteria.addIn("states.lifecycleState", optionLifecycleStates)
                }

                val effectiveTargets = when {
                    effectiveLifecycleState == null -> branchTargets
                    isAvailabilityStyleStateFilter -> setOf(effectiveLifecycleState)
                    else -> branchTargets.intersect(setOf(effectiveLifecycleState))
                }
                return criteria.applyExactEffectiveLifecyclePairs(effectiveTargets)
            }

            return when (state) {
                /**
                 * OUT_OF_STOCK in the [GetOptionInventoriesRequest] context means "not purchasable from the retailer's perspective":
                 * - Includes options that are truly unavailable for purchase (state = SALES_PAUSED)
                 * - Excludes options with allowSalesWhenOutOfStock = true (since state = FOR_SALE)
                 *
                 * When [effectiveLifecycleState] is null, keep [excludePublishedUnderUnpublishedParent] instead of
                 * [applyEffectiveLifecycleTargets]: OUT_OF_STOCK historically excludes published options under
                 * unpublished products. When an effective filter is set, it goes through
                 * [applyEffectiveLifecycleTargets] instead.
                 */
                State.OUT_OF_STOCK -> {
                    val brandInventoryLifecycleStates = LifecycleState.BRAND_INVENTORY_LIFECYCLE_STATES
                    val lifecycleCriteria = if (effectiveLifecycleState == null) {
                        excludePublishedUnderUnpublishedParent(brandInventoryLifecycleStates)
                    } else {
                        applyEffectiveLifecycleTargets(brandInventoryLifecycleStates)
                    }
                    lifecycleCriteria.addEq("states.state", Product.State.SALES_PAUSED)
                }
                State.AVAILABILITY_IN_STOCK -> {
                    addEq("brandAvailability", Product.BrandAvailability.IN_STOCK)
                        .applyEffectiveLifecycleTargets(allowedOptionLifecycleStates)
                        .applyIf(isPreorderTabEnabled) {
                            filterNotPreorderOrderabilityType()
                        }
                }
                /**
                 * in this context, AVAILABILITY_OUT_OF_STOCK means "available units <= 0":
                 */
                State.AVAILABILITY_OUT_OF_STOCK -> {
                    addEq("brandAvailability", Product.BrandAvailability.OUT_OF_STOCK)
                        .applyEffectiveLifecycleTargets(allowedOptionLifecycleStates)
                        .applyIf(isPreorderTabEnabled) {
                            filterNotPreorderOrderabilityType()
                        }
                }
                State.ORDERABILITY_PREORDER -> {
                    addEq(ORDERABILITY_TYPE_PATH, ProductOption.OrderabilityType.PREORDER)
                        .applyEffectiveLifecycleTargets(allowedOptionLifecycleStates)
                }
                /**
                 * Scopes to effectively-unpublished options, matching what the Unpublished tab reaches via
                 * `effectiveLifecycleState = UNPUBLISHED`. Deliberately absent from [PUBLISHED_ONLY_STATES]:
                 * this branch supplies UNPUBLISHED as its own effective target, so pinning PUBLISHED on top
                 * would AND two disjoint restrictions and match nothing.
                 */
                State.AVAILABILITY_UNPUBLISHED -> {
                    applyEffectiveLifecycleTargets(setOf(LifecycleState.UNPUBLISHED))
                }
                else -> {
                    applyEffectiveLifecycleTargets(allowedOptionLifecycleStates)
                }
            }
        }
    }
}

private fun ProductOptionInventoryStatus.toProto(): ProductInventoryStatusProto = when (this) {
    ProductOptionInventoryStatus.IN_STOCK -> ProductInventoryStatusProto.IN_STOCK
    ProductOptionInventoryStatus.LOW_STOCK -> ProductInventoryStatusProto.LOW_STOCK
    ProductOptionInventoryStatus.OUT_OF_STOCK -> ProductInventoryStatusProto.OUT_OF_STOCK
}
