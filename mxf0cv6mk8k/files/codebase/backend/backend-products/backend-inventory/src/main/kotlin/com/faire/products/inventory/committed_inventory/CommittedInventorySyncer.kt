// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.products.inventory.committed_inventory

import com.faire.catalogs.inventory.InventoryLocationManagedBy
import com.faire.catalogs.products.inventory.InventoryServiceClient
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.INVENTORY_LOCATION
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.mapNotNullValues
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.orders.DbOrderItemTable
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.product.DbBackendProductOptionTable
import com.faire.product.DbBackendProductTable
import com.faire.product.ProductCreationSource
import com.faire.product.ProductOptionQueries
import com.faire.product.inventory.InventoryLocationQueries
import com.faire.products.inventory.InventoryAdjustment
import com.faire.products.inventory.InventoryQuantity
import com.faire.products.inventory.OptionInventoryKey
import com.faire.products.inventory.OrderingProductInventorySetting
import com.faire.products.inventory.ProductInventoryAdjuster
import com.faire.proto.data.Product
import com.faire.settings.Settings
import com.faire.yawn.project.YawnProjections
import com.google.common.hash.Hashing
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.INVENTORY)

private const val PRODUCT_OPTION_PAGE_SIZE = 500

private val SYNC_CHANGE_SOURCE = ProductCreationSource(
    createdBy = Product.CreatedBy.FAIRE,
    createdByUserToken = null,
    createdWith = Product.CreatedWith.ORDER_MANAGEMENT,
)

private data class BrandAndFaireLocationTokens(
    val brandLocationToken: Token<INVENTORY_LOCATION>,
    val faireLocationToken: Token<INVENTORY_LOCATION>?,
)

/**
 * How a caller wants committed inventory re-synced.
 *
 * [idempotenceTokenOperation] and [backfillId] scope the idempotence tokens of the published
 * adjustments, so a retry within the same backfill run republishes the same token instead of
 * applying a delta twice.
 */
internal data class CommittedInventorySyncOptions(
    val idempotenceTokenOperation: String,
    val backfillId: String,
    val dryRun: Boolean,
    val updateOnHandInventory: Boolean,
)

/**
 * Re-syncs the committed inventory of product options with the quantities of their unfulfilled
 * order items.
 *
 * Shared by [SyncCommittedInventoryForBrandBackfill], which syncs every product option of the
 * brands it selects from the database, and [SyncCommittedInventoryForProductOptionS3Backfill],
 * which syncs only the product options listed in a file in S3.
 */
@Singleton
internal class CommittedInventorySyncer @Inject constructor(
    private val inventoryServiceClient: InventoryServiceClient,
    private val productInventoryAdjuster: ProductInventoryAdjuster,
    private val settings: Settings,
    private val transactor: Transactor,
) {
    /**
     * Each page of products is read along with all of that page's product options, and their
     * options are then synced in batches of [PRODUCT_OPTION_PAGE_SIZE]. Each batch reads its
     * unfulfilled order-item quantities and then the committed units catalogs holds for it, the same
     * way and for the same reasons as [syncForProductOptions], so `expected` and `current` are read
     * moments apart rather than minutes apart across the brand.
     *
     * Paging by product rather than by product option keeps the keyset query's `ORDER BY` bounded by
     * the brand's product count rather than its (often much larger) option/SKU count, since
     * product_options has no index usable for an efficient brand_token + token keyset scan.
     */
    fun syncForBrand(brandToken: Token<BRAND>, options: CommittedInventorySyncOptions) {
        val (brandLocationToken, faireLocationToken) = findBrandAndFaireLocationTokens(brandToken) ?: return
        val inventoryLocationTokens = listOfNotNull(brandLocationToken, faireLocationToken)

        val productPageSize = settings.get(OrderingProductInventorySetting.COMMITTED_INVENTORY_SYNC_PRODUCT_PAGE_SIZE)

        var cursorToken: Token<PRODUCT>? = null
        do {
            val (productTokenPage, inventoryKeys) = transactor.callPrimaryReadOnly { session ->
                val productTokens = getProductTokensPage(session, brandToken, cursorToken, productPageSize)
                val inventoryKeys = ProductOptionQueries
                    .findProductAndOptionTokensByProductTokens(session, brandToken, productTokens)
                    .map { (productToken, productOptionToken) ->
                        OptionInventoryKey(productToken = productToken, optionToken = productOptionToken)
                    }
                productTokens to inventoryKeys
            }

            for (inventoryKeyPage in inventoryKeys.chunked(PRODUCT_OPTION_PAGE_SIZE)) {
                val inventoryKeysByProductOptionToken = inventoryKeyPage.associateBy { it.optionToken }

                val expectedCommittedUnitsByLocation = transactor.callPrimaryReadOnly { session ->
                    getExpectedCommittedUnitsByLocation(
                        session = session,
                        brandToken = brandToken,
                        onlyProductOptionTokens = inventoryKeysByProductOptionToken.keys,
                        brandLocationToken = brandLocationToken,
                        faireLocationToken = faireLocationToken,
                    )
                }

                val currentCommittedUnitsByLocation = inventoryServiceClient
                    .getLocationCommittedUnits(inventoryKeysByProductOptionToken.keys)

                for (inventoryLocationToken in inventoryLocationTokens) {
                    syncCommittedInventoryForProductPage(
                        brandToken = brandToken,
                        inventoryKeysToExpectedCommittedUnits = expectedCommittedUnitsByLocation[inventoryLocationToken]
                            .orEmpty()
                            .byInventoryKey(inventoryKeysByProductOptionToken),
                        inventoryKeysToCurrentCommittedUnits = currentCommittedUnitsByLocation[inventoryLocationToken]
                            .orEmpty()
                            .byInventoryKey(inventoryKeysByProductOptionToken),
                        options = options,
                        inventoryLocationToken = inventoryLocationToken,
                        // A null location is the same as BRAND, so single-location brands keep their existing tokens.
                        idempotenceInventoryLocationToken = inventoryLocationToken.takeIf { faireLocationToken != null },
                    )
                }
            }

            // Empty page happens when the brand has 0 products, or an exact multiple of the page
            // size (the previous page was full, so the loop continues once more).
            cursorToken = productTokenPage.lastOrNull() ?: break
        } while (productTokenPage.size >= productPageSize)
    }

    private fun findBrandAndFaireLocationTokens(brandToken: Token<BRAND>): BrandAndFaireLocationTokens? {
        val locationTokens = transactor.callPrimaryReadOnly { session ->
            val inventoryLocations = InventoryLocationQueries.findByBrandToken(session, brandToken)
            inventoryLocations.singleOrNull { it.managedBy == InventoryLocationManagedBy.BRAND }?.let { brandLocation ->
                BrandAndFaireLocationTokens(
                    brandLocationToken = brandLocation.token,
                    faireLocationToken = inventoryLocations
                        .singleOrNull { it.managedBy == InventoryLocationManagedBy.FAIRE }
                        ?.token,
                )
            }
        }
        if (locationTokens == null) {
            logger.error(
                "Skipping committed inventory sync for a brand without a BRAND-managed inventory location",
                mapOf("brandToken" to brandToken),
            )
        }
        return locationTokens
    }

    /**
     * Re-syncs only [productOptionTokens], leaving every other product option of their brands
     * alone. Both sides of the comparison are read by product option token, so the cost of a sync
     * is proportional to the size of the list rather than to the size of the brands' catalogs.
     *
     * Product options catalogs tracks no committed inventory for, and tokens that do not resolve to
     * a product option at all, are skipped -- there is no committed inventory to correct for them.
     *
     * The tokens are grouped by brand and each brand's options are then processed in pages of
     * [PRODUCT_OPTION_PAGE_SIZE], so that a page always belongs to a single brand and a caller
     * passing a large list cannot turn one sync into a single huge `IN` query. Grouping follows the
     * order the tokens were passed in, so retrying the same list pages it the same way and
     * republishes the same idempotence tokens.
     *
     * ### Why the current committed units come from catalogs rather than the local replica
     *
     * The published adjustment is a delta, `expected - current`, and catalogs applies it to whatever
     * it holds by the time the job runs. The correction is therefore only right if the value it was
     * computed against is the value catalogs still holds. Reading `current` from this service's
     * replica of committed inventory makes that strictly harder: the replica trails catalogs by the
     * event replication lag, and stays behind for as long as replicating an event keeps failing, so
     * the delta is computed against a value catalogs may already have moved past.
     *
     * ### Why the order items are read before the committed units
     *
     * A correction goes wrong when an order is counted in `expected` but its own committed
     * adjustment has not reached catalogs yet at the time `current` is read: the order is then
     * counted twice, once by us and once by its own adjustment, and committed ends up too high.
     * Reading order items first and committed units second shrinks the set of orders that can be in
     * that state to those placed between the two reads, so the reads are deliberately sequential
     * rather than sharing one transaction. Widening the gap further would eventually invert the
     * problem -- an order placed after `expected` was read but whose adjustment lands before
     * `current` is read gets cancelled out by our delta, leaving committed too low -- so the gap is
     * kept to whatever the two reads take rather than tuned.
     *
     * Too high means holding inventory that is not really committed, which under-sells; too low
     * means selling inventory that is already committed. The read order keeps the residual error on
     * the under-selling side.
     */
    fun syncForProductOptions(
        productOptionTokens: List<Token<PRODUCT_OPTION>>,
        options: CommittedInventorySyncOptions,
    ) {
        val inventoryKeysByBrand = getInventoryKeysByBrand(productOptionTokens.distinct())

        for ((brandToken, inventoryKeys) in inventoryKeysByBrand) {
            val (brandLocationToken, faireLocationToken) = findBrandAndFaireLocationTokens(brandToken) ?: continue
            if (faireLocationToken != null) {
                syncProductOptionsForMultiLocationBrand(
                    brandToken = brandToken,
                    inventoryKeys = inventoryKeys,
                    brandLocationToken = brandLocationToken,
                    faireLocationToken = faireLocationToken,
                    options = options,
                )
                continue
            }
            for (inventoryKeyPage in inventoryKeys.chunked(PRODUCT_OPTION_PAGE_SIZE)) {
                val inventoryKeysByProductOptionToken = inventoryKeyPage.associateBy { it.optionToken }
                val productOptionTokenPage = inventoryKeyPage.map { it.optionToken }

                val expectedCommittedUnits = transactor.callPrimaryReadOnly { session ->
                    getExpectedCommittedUnitsForProductOptions(session, productOptionTokenPage)
                }

                val currentCommittedUnits = getCurrentCommittedUnitsFromCatalogs(productOptionTokenPage.toSet())

                syncCommittedInventoryForProductOptionPage(
                    brandToken = brandToken,
                    inventoryKeysToExpectedCommittedUnits = expectedCommittedUnits
                        .byInventoryKey(inventoryKeysByProductOptionToken),
                    inventoryKeysToCurrentCommittedUnits = currentCommittedUnits
                        .byInventoryKey(inventoryKeysByProductOptionToken),
                    options = options,
                    inventoryLocationToken = null,
                )
            }
        }
    }

    private fun syncProductOptionsForMultiLocationBrand(
        brandToken: Token<BRAND>,
        inventoryKeys: List<OptionInventoryKey>,
        brandLocationToken: Token<INVENTORY_LOCATION>,
        faireLocationToken: Token<INVENTORY_LOCATION>,
        options: CommittedInventorySyncOptions,
    ) {
        for (inventoryKeyPage in inventoryKeys.chunked(PRODUCT_OPTION_PAGE_SIZE)) {
            val inventoryKeysByProductOptionToken = inventoryKeyPage.associateBy { it.optionToken }

            val expectedCommittedUnitsByLocation = transactor.callPrimaryReadOnly { session ->
                getExpectedCommittedUnitsByLocation(
                    session = session,
                    brandToken = brandToken,
                    onlyProductOptionTokens = inventoryKeysByProductOptionToken.keys,
                    brandLocationToken = brandLocationToken,
                    faireLocationToken = faireLocationToken,
                )
            }

            val currentCommittedUnitsByLocation = inventoryServiceClient
                .getLocationCommittedUnits(inventoryKeysByProductOptionToken.keys)

            for (inventoryLocationToken in listOf(brandLocationToken, faireLocationToken)) {
                syncCommittedInventoryForProductOptionPage(
                    brandToken = brandToken,
                    inventoryKeysToExpectedCommittedUnits = expectedCommittedUnitsByLocation[inventoryLocationToken]
                        .orEmpty()
                        .byInventoryKey(inventoryKeysByProductOptionToken),
                    inventoryKeysToCurrentCommittedUnits = currentCommittedUnitsByLocation[inventoryLocationToken]
                        .orEmpty()
                        .byInventoryKey(inventoryKeysByProductOptionToken),
                    options = options,
                    inventoryLocationToken = inventoryLocationToken,
                )
            }
        }
    }

    /**
     * Reads the committed units catalogs holds, which is the value the published adjustments will be
     * applied to.
     *
     * Called outside any transaction: this is a call to another service, and holding a transaction
     * open across it would put its latency on a database connection.
     */
    private fun getCurrentCommittedUnitsFromCatalogs(
        productOptionTokens: Set<Token<PRODUCT_OPTION>>,
    ): Map<Token<PRODUCT_OPTION>, InventoryQuantity.Quantity> {
        val currentCommittedUnits = inventoryServiceClient.getCommittedUnits(productOptionTokens)

        if (currentCommittedUnits.size < productOptionTokens.size) {
            logger.warn(
                "Skipping product options that catalogs tracks no committed inventory for",
                mapOf("skippedCount" to productOptionTokens.size - currentCommittedUnits.size),
            )
        }

        return currentCommittedUnits
    }

    /**
     * Resolves the brand and product of each token in pages, so that resolving a large list does not
     * turn into a single huge `IN` query either.
     *
     * The product comes from the product option row rather than from the inventory or order-item
     * rows the quantities are read from, since it is the one part of the key that does not change
     * under the sync.
     */
    private fun getInventoryKeysByBrand(
        productOptionTokens: List<Token<PRODUCT_OPTION>>,
    ): Map<Token<BRAND>, List<OptionInventoryKey>> {
        val productOptionsByToken = productOptionTokens.chunked(PRODUCT_OPTION_PAGE_SIZE)
            .flatMap { productOptionTokenPage ->
                transactor.callPrimaryReadOnly { session ->
                    session.createYawnProjectedCriteria(DbBackendProductOptionTable) { productOptions ->
                        addIn(productOptions.token, productOptionTokenPage)
                        project(
                            YawnProjections.triple(
                                productOptions.token,
                                productOptions.brandToken,
                                productOptions.productToken,
                            ),
                        )
                    }.list()
                }
            }
            .associateBy { (productOptionToken, _, _) -> productOptionToken }

        if (productOptionsByToken.size < productOptionTokens.size) {
            logger.warn(
                "Skipping product option tokens that are not in the database",
                mapOf("skippedCount" to productOptionTokens.size - productOptionsByToken.size),
            )
        }

        return productOptionTokens
            .mapNotNull { productOptionsByToken[it] }
            .groupBy(
                keySelector = { (_, brandToken, _) -> brandToken },
                valueTransform = { (productOptionToken, _, productToken) ->
                    OptionInventoryKey(productToken = productToken, optionToken = productOptionToken)
                },
            )
    }

    /**
     * Re-keys quantities read by product option token onto the inventory keys the page resolved,
     * which is where the product token comes from.
     */
    private fun Map<Token<PRODUCT_OPTION>, InventoryQuantity.Quantity>.byInventoryKey(
        inventoryKeysByProductOptionToken: Map<Token<PRODUCT_OPTION>, OptionInventoryKey>,
    ): Map<OptionInventoryKey, InventoryQuantity.Quantity> {
        return entries.associate { (productOptionToken, quantity) ->
            inventoryKeysByProductOptionToken.getValue(productOptionToken) to quantity
        }
    }

    private fun syncCommittedInventoryForProductPage(
        brandToken: Token<BRAND>,
        inventoryKeysToExpectedCommittedUnits: Map<OptionInventoryKey, InventoryQuantity.Quantity>,
        inventoryKeysToCurrentCommittedUnits: Map<OptionInventoryKey, InventoryQuantity.Quantity>,
        options: CommittedInventorySyncOptions,
        inventoryLocationToken: Token<INVENTORY_LOCATION>,
        idempotenceInventoryLocationToken: Token<INVENTORY_LOCATION>?,
    ) {
        val allAdjustments = computeAdjustmentsToPublish(
            brandToken = brandToken,
            inventoryKeysToExpectedCommittedUnits = inventoryKeysToExpectedCommittedUnits,
            inventoryKeysToCurrentCommittedUnits = inventoryKeysToCurrentCommittedUnits,
            options = options,
            inventoryLocationToken = inventoryLocationToken,
        )

        // Nested map - Map<productToken, Map<optionToken, adjustment>>
        val allAdjustmentsByProductToken = allAdjustments.entries.groupBy { it.key.productToken }
            .mapValues { (_, adjustmentsByInventoryKey) ->
                adjustmentsByInventoryKey.associate { it.key.optionToken to it.value }
            }

        for ((productToken, adjustments) in allAdjustmentsByProductToken) {
            publishAdjustments(
                options = options,
                brandToken = brandToken,
                productToken = productToken,
                adjustments = adjustments,
                idempotenceToken = computeProductIdempotenceToken(
                    options = options,
                    productToken = productToken,
                    adjustments = adjustments,
                    inventoryLocationToken = idempotenceInventoryLocationToken,
                ),
                inventoryLocationToken = inventoryLocationToken,
            )
        }
    }

    /**
     * Publishes one adjustment per product option rather than one per product, so that an option's
     * idempotence token depends only on that option and its own delta.
     *
     * [SyncCommittedInventoryForProductOptionS3Backfill] reads its cohort one batch of CSV lines at
     * a time and cannot see that an option it is adjusting also appears in another batch. A
     * product-scoped token covers every option of that product in the batch, so an option listed
     * twice alongside different options would produce two different tokens and be adjusted twice.
     * An option-scoped token republishes the same value, which the inventory service deduplicates.
     */
    private fun syncCommittedInventoryForProductOptionPage(
        brandToken: Token<BRAND>,
        inventoryKeysToExpectedCommittedUnits: Map<OptionInventoryKey, InventoryQuantity.Quantity>,
        inventoryKeysToCurrentCommittedUnits: Map<OptionInventoryKey, InventoryQuantity.Quantity>,
        options: CommittedInventorySyncOptions,
        inventoryLocationToken: Token<INVENTORY_LOCATION>?,
    ) {
        val allAdjustments = computeAdjustmentsToPublish(
            brandToken = brandToken,
            inventoryKeysToExpectedCommittedUnits = inventoryKeysToExpectedCommittedUnits,
            inventoryKeysToCurrentCommittedUnits = inventoryKeysToCurrentCommittedUnits,
            options = options,
            inventoryLocationToken = inventoryLocationToken,
        )

        for ((inventoryKey, adjustment) in allAdjustments) {
            publishAdjustments(
                options = options,
                brandToken = brandToken,
                productToken = inventoryKey.productToken,
                adjustments = mapOf(inventoryKey.optionToken to adjustment),
                idempotenceToken = computeProductOptionIdempotenceToken(
                    options = options,
                    productOptionToken = inventoryKey.optionToken,
                    adjustment = adjustment,
                    inventoryLocationToken = inventoryLocationToken,
                ),
                inventoryLocationToken = inventoryLocationToken,
            )
        }
    }

    /**
     * The adjustments a page needs to publish, which is none for a dry run -- a dry run still logs
     * what it would have published.
     */
    private fun computeAdjustmentsToPublish(
        brandToken: Token<BRAND>,
        inventoryKeysToExpectedCommittedUnits: Map<OptionInventoryKey, InventoryQuantity.Quantity>,
        inventoryKeysToCurrentCommittedUnits: Map<OptionInventoryKey, InventoryQuantity.Quantity>,
        options: CommittedInventorySyncOptions,
        inventoryLocationToken: Token<INVENTORY_LOCATION>?,
    ): Map<OptionInventoryKey, InventoryAdjustment.Adjustment> {
        // Only adjust inventory if current committed units differs from the expected committed units
        val adjustmentsFromOrderItems = inventoryKeysToExpectedCommittedUnits
            .mapNotNullValues { (inventoryKey, expectedCommittedUnits) ->
                val currentCommittedUnits = inventoryKeysToCurrentCommittedUnits[inventoryKey] ?: return@mapNotNullValues null
                val adjustmentQuantity = expectedCommittedUnits.quantity - currentCommittedUnits.quantity
                if (adjustmentQuantity == 0L) {
                    null
                } else {
                    InventoryAdjustment.Adjustment(adjustmentQuantity)
                }
            }

        // Also need to check for any product options with currently non-zero committed units but NO unfulfilled order items
        // This means that the committed units should be set to 0.
        val inventoryKeysToNonZeroCommittedUnits = inventoryKeysToCurrentCommittedUnits.filter { it.value.quantity > 0 }

        val adjustmentsToZero = inventoryKeysToNonZeroCommittedUnits.filter { entry ->
            val expectedCommittedUnits = inventoryKeysToExpectedCommittedUnits[entry.key]
            expectedCommittedUnits == null || expectedCommittedUnits == InventoryQuantity.Quantity.Zero
        }.mapValues { InventoryAdjustment.Adjustment(it.value.quantity * -1) }

        val allAdjustments = adjustmentsFromOrderItems + adjustmentsToZero

        logger.info(
            "Syncing committed inventory for brand $brandToken",
            listOfNotNull(
                "brandToken" to brandToken,
                inventoryLocationToken?.let { "inventoryLocationToken" to it },
                "adjustments" to allAdjustments,
            ).toMap(),
        )

        return if (options.dryRun) mapOf() else allAdjustments
    }

    private fun publishAdjustments(
        options: CommittedInventorySyncOptions,
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
        adjustments: Map<Token<PRODUCT_OPTION>, InventoryAdjustment.Adjustment>,
        idempotenceToken: String,
        inventoryLocationToken: Token<INVENTORY_LOCATION>?,
    ) {
        if (options.updateOnHandInventory) {
            productInventoryAdjuster.adjustOnHandAndCommittedUnitsEquallyAsync(
                idempotenceToken = idempotenceToken,
                brandToken = brandToken,
                productToken = productToken,
                adjustments = adjustments,
                changeSource = SYNC_CHANGE_SOURCE,
                inventoryLocationToken = inventoryLocationToken,
            )
        } else {
            productInventoryAdjuster.adjustCommittedUnitsAsync(
                idempotenceToken = idempotenceToken,
                brandToken = brandToken,
                productToken = productToken,
                adjustments = adjustments,
                changeSource = SYNC_CHANGE_SOURCE,
                inventoryLocationToken = inventoryLocationToken,
            )
        }
    }

    /**
     * Derived from the adjustments rather than random (the default) so that retrying a batch whose
     * earlier pages already committed republishes the same token, which the inventory service
     * deduplicates instead of applying the adjustment a second time.
     *
     * [CommittedInventorySyncOptions.backfillId] scopes the token to one backfill run, so a later
     * run is still able to apply the same delta again if it is genuinely needed.
     */
    private fun computeProductIdempotenceToken(
        options: CommittedInventorySyncOptions,
        productToken: Token<PRODUCT>,
        adjustments: Map<Token<PRODUCT_OPTION>, InventoryAdjustment.Adjustment>,
        inventoryLocationToken: Token<INVENTORY_LOCATION>?,
    ): String {
        val canonicalAdjustments = adjustments.entries
            .sortedBy { it.key.id }
            .joinToString(separator = ",") { (optionToken, adjustment) -> "${optionToken.id}=${adjustment.quantity}" }

        return listOfNotNull(
            options.idempotenceTokenOperation,
            options.backfillId,
            productToken.id,
            inventoryLocationToken?.id,
            Hashing.sha256().hashString(canonicalAdjustments, Charsets.UTF_8).toString(),
        ).joinToString("|")
    }

    /**
     * Scoped to a single product option and its delta, so that the token does not depend on which
     * other options happened to be adjusted alongside it.
     *
     * @see syncCommittedInventoryForProductOptionPage
     */
    private fun computeProductOptionIdempotenceToken(
        options: CommittedInventorySyncOptions,
        productOptionToken: Token<PRODUCT_OPTION>,
        adjustment: InventoryAdjustment.Adjustment,
        inventoryLocationToken: Token<INVENTORY_LOCATION>?,
    ): String {
        return listOfNotNull(
            options.idempotenceTokenOperation,
            options.backfillId,
            productOptionToken.id,
            inventoryLocationToken?.id,
            adjustment.quantity.toString(),
        ).joinToString("|")
    }

    private fun getExpectedCommittedUnitsByLocation(
        session: ReadSession,
        brandToken: Token<BRAND>,
        onlyProductOptionTokens: Set<Token<PRODUCT_OPTION>>?,
        brandLocationToken: Token<INVENTORY_LOCATION>,
        faireLocationToken: Token<INVENTORY_LOCATION>?,
    ): Map<Token<INVENTORY_LOCATION>, Map<Token<PRODUCT_OPTION>, InventoryQuantity.Quantity>> {
        return session.createYawnProjectedCriteria(DbOrderItemTable) { orderItems ->
            val brandOrders = UnfulfilledOrderItemRestrictions.addUnfulfilledOrderItemRestrictions(this, orderItems)
            val brands = join(brandOrders.brand)
            addEq(brands.token, brandToken)
            if (onlyProductOptionTokens != null) {
                addIn(orderItems.productOptionToken, onlyProductOptionTokens)
            }
            project(
                YawnProjections.triple(
                    orderItems.productOptionToken,
                    brandOrders.inventoryLocationToken,
                    orderItems.quantity,
                ),
            )
        }
            .list()
            // defensively account for null location tokens as BRAND
            .groupBy { (_, inventoryLocationToken, _) ->
                faireLocationToken?.takeIf { it == inventoryLocationToken } ?: brandLocationToken
            }
            .mapValues { (_, rows) ->
                rows.groupBy(
                    keySelector = { (productOptionToken, _, _) -> productOptionToken },
                    valueTransform = { (_, _, quantity) -> quantity },
                ).mapValues { (_, quantities) -> InventoryQuantity.Quantity.get(quantities.sum()) }
            }
    }

    /**
     * Keyed by product option token rather than by inventory key, since the caller already resolved
     * each option's product from the product option row.
     */
    private fun getExpectedCommittedUnitsForProductOptions(
        session: ReadSession,
        productOptionTokens: List<Token<PRODUCT_OPTION>>,
    ): Map<Token<PRODUCT_OPTION>, InventoryQuantity.Quantity> {
        return session.createYawnProjectedCriteria(DbOrderItemTable) { orderItems ->
            UnfulfilledOrderItemRestrictions.addUnfulfilledOrderItemRestrictions(this, orderItems)
            addIn(orderItems.productOptionToken, productOptionTokens)
            project(YawnProjections.pair(orderItems.productOptionToken, orderItems.quantity))
        }
            .list()
            .groupBy(keySelector = { (productOptionToken, _) -> productOptionToken }, valueTransform = { it.second })
            .mapValues { (_, quantities) -> InventoryQuantity.Quantity.get(quantities.sum()) }
    }

    private fun getProductTokensPage(
        session: ReadSession,
        brandToken: Token<BRAND>,
        cursorToken: Token<PRODUCT>?,
        pageSize: Int,
    ): List<Token<PRODUCT>> {
        return session.createYawnCriteria(DbBackendProductTable) { products ->
            addEq(products.brandToken, brandToken)
            if (cursorToken != null) {
                addGt(products.token, cursorToken)
            }
            orderAsc(products.token)
        }
            .maxResults(pageSize)
            .list()
            .map { it.token }
    }
}
