package com.faire.fulfillment.staging_simulation

import com.faire.api.ApiException
import com.faire.api.requireRequest
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.FULFILLMENT_PRODUCT_VENDOR_MATCHES
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.env.Env
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.products.inventory.InventoryIdempotenceTokenComputer
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState
import com.faire.proto.data.ProductOption
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentProductVendorMatches
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentProductVendorMatchesQueries
import com.faire.shipping.fulfillment.persistence.queries.ProductVendorMatch
import com.faire.shipping.fulfillment.service.FulfillmentInFlightCases
import com.faire.shipping.fulfillment.service.FulfillmentInventorySyncApplier
import com.faire.shipping.fulfillment.service.FulfillmentInventorySyncDecisionResolver.SyncDecision
import com.faire.shipping.fulfillment.service.FulfillmentInventorySyncOperation
import com.faire.shipping.fulfillment.service.FulfillmentOnHandCasesCalculator
import com.faire.shipping.fulfillment.service.FulfillmentSyncCatalogProductsFetcher
import com.faire.shipping.fulfillment.service.FulfillmentSyncInventoryItem
import com.faire.shipping.fulfillment.service.InventoryItem
import com.faire.shipping.proto.FulfillmentVendor
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime
import java.util.UUID

internal data class SimulateFulfillmentInventorySyncResult(
    val writtenDecisionByOptionToken: Map<Token<PRODUCT_OPTION>, SyncDecision>,
    val vendorInventoryIdByOptionToken: Map<Token<PRODUCT_OPTION>, String>,
    val inFlightFormulaApplied: Boolean = false,
)

internal data class SimulatedInventoryCatalogOption(
    val productToken: Token<PRODUCT>,
    val productOptionToken: Token<PRODUCT_OPTION>,
    val productName: String,
    val optionName: String,
    val sku: String?,
    val unitMultiplier: Long,
    val vendorInventoryId: String?,
)

@Singleton
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class SimulateFulfillmentInventorySyncService @Inject constructor(
    @CrdbDefaultCustom private val transactor: Transactor,
    private val catalogProductsFetcher: FulfillmentSyncCatalogProductsFetcher,
    private val inventorySyncApplier: FulfillmentInventorySyncApplier,
    private val dbFulfillmentProductVendorMatchesFactory: DbFulfillmentProductVendorMatches.Factory,
    private val clock: Clock,
    private val env: Env,
    private val matchGuard: StagingFulfillmentProductMatchGuard,
    inventoryIdempotenceTokenComputerFactory: InventoryIdempotenceTokenComputer.Factory,
) {
    private val inventoryIdempotenceTokenComputer by lazy {
        inventoryIdempotenceTokenComputerFactory.create(SimulateFulfillmentInventorySyncService::class)
    }

    fun listOptions(brandToken: Token<BRAND>): List<SimulatedInventoryCatalogOption> {
        val catalogOptions = loadCatalogOptions(brandToken)
        val vendorMatches = findVendorMatches(catalogOptions.mapToSet { it.optionToken })
        return catalogOptions.asSequence()
            .mapNotNull { catalogOption ->
                val productToken = catalogOption.product.token?.toToken<PRODUCT>() ?: return@mapNotNull null
                SimulatedInventoryCatalogOption(
                    productToken = productToken,
                    productOptionToken = catalogOption.optionToken,
                    productName = catalogOption.product.name.orEmpty(),
                    optionName = catalogOption.option.displayName ?: catalogOption.option.name.orEmpty(),
                    sku = catalogOption.option.brandCode,
                    unitMultiplier = catalogOption.product.unitMultiplier ?: 1L,
                    vendorInventoryId = vendorMatches[catalogOption.optionToken]?.vendorInventoryId,
                )
            }
            .sortedWith(
                compareBy(
                    { it.productName },
                    { it.optionName },
                    { it.productOptionToken.id },
                ),
            )
            .toList()
    }

    fun simulate(
        brandToken: Token<BRAND>,
        inventoryItemByOptionToken: Map<Token<PRODUCT_OPTION>, InventoryItem>,
    ): SimulateFulfillmentInventorySyncResult {
        val productByOptionToken = loadCatalogOptions(brandToken).associate { it.optionToken to it.product }
        val brandInventoryByOptionToken = inventoryItemByOptionToken.filterKeys { it in productByOptionToken }
        val existingMatches = findVendorMatches(brandInventoryByOptionToken.keys)

        val inventoryItems = brandInventoryByOptionToken.mapNotNull { (optionToken, inventoryItem) ->
            val productToken = productByOptionToken[optionToken]?.token?.toToken<PRODUCT>()
                ?: return@mapNotNull null
            FulfillmentSyncInventoryItem(
                productToken = productToken,
                optionToken = optionToken,
                inventoryItem = inventoryItem,
            ).withVendorMatch(existingMatches[optionToken])
        }
        val inFlightCasesByMatchToken = inventorySyncApplier.readInFlightCases(
            brandToken = brandToken,
            vendorMatchTokens = inventoryItems.mapNotNull { it.vendorMatchToken },
        )
        rejectOverflowingQuantities(inventoryItems, productByOptionToken, inFlightCasesByMatchToken)

        val resolvedMatches = createMissingSimulatedVendorMatches(brandToken, inventoryItems)
        val writtenDecisionByOptionToken = inventorySyncApplier.syncInventoryItems(
            brandToken = brandToken,
            inventoryIdempotenceTokenComputer = inventoryIdempotenceTokenComputer,
            operation = FulfillmentInventorySyncOperation.INVENTORY_SYNC,
            products = productByOptionToken.values.distinctBy { it.token },
            inventoryItems = inventoryItems.map { item ->
                val match = resolvedMatches[item.optionToken]
                if (match == null) item else item.withVendorMatch(match)
            },
            inFlightCasesByMatchToken = inFlightCasesByMatchToken,
        )
        return SimulateFulfillmentInventorySyncResult(
            writtenDecisionByOptionToken = writtenDecisionByOptionToken,
            vendorInventoryIdByOptionToken = (existingMatches + resolvedMatches).mapValues { it.value.vendorInventoryId },
            inFlightFormulaApplied = inFlightCasesByMatchToken != null &&
                inventoryItems.any { it.inventoryItem.fulfillableQuantity != null },
        )
    }

    private fun createMissingSimulatedVendorMatches(
        brandToken: Token<BRAND>,
        inventoryItems: List<FulfillmentSyncInventoryItem>,
    ): Map<Token<PRODUCT_OPTION>, ProductVendorMatch> {
        val optionsByProduct = inventoryItems
            .filter { it.vendorMatchToken == null }
            .groupBy(FulfillmentSyncInventoryItem::productToken, FulfillmentSyncInventoryItem::optionToken)
        if (optionsByProduct.isEmpty()) return mapOf()
        check(!env.isProduction) { "Simulated vendor matches cannot be created in production" }
        return matchGuard.tryWithBrandLock(brandToken) {
            createSimulatedVendorMatches(optionsByProduct)
        } ?: throw ApiException.conflict("A vendor sync is in progress for this brand. Retry the simulation.")
    }

    private fun createSimulatedVendorMatches(
        optionsByProduct: Map<Token<PRODUCT>, List<Token<PRODUCT_OPTION>>>,
    ): Map<Token<PRODUCT_OPTION>, ProductVendorMatch> {
        val now = clock.currentDateTime()
        return transactor.callPrimary { session ->
            val matchesByProduct = FulfillmentProductVendorMatchesQueries.listByProductTokens(
                session = session,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                productTokens = optionsByProduct.keys.toList(),
            ).groupBy { it.productToken }
            buildMap {
                for ((productToken, optionTokens) in optionsByProduct) {
                    val matches = matchesByProduct[productToken].orEmpty()
                    val baseMatch = matches.firstOrNull { it.productOptionToken == null }
                    if (baseMatch == null) {
                        createSimulatedMatch(session, productToken, null, now)
                    } else if (!SimulatedFulfillmentVendorIds.isSimulated(baseMatch.vendorProductId, baseMatch.vendorInventoryId)) {
                        continue
                    }
                    val matchesByOption = matches.associateBy { it.productOptionToken }
                    for (optionToken in optionTokens) {
                        val match = matchesByOption[optionToken] ?: createSimulatedMatch(session, productToken, optionToken, now)
                        put(
                            optionToken,
                            ProductVendorMatch(
                                vendorInventoryId = match.vendorInventoryId,
                                productToken = productToken,
                                productOptionToken = optionToken,
                                token = match.token,
                                prepackRecipe = match.prepackRecipe,
                            ),
                        )
                    }
                }
            }
        }
    }

    private fun createSimulatedMatch(
        session: WriteSession,
        productToken: Token<PRODUCT>,
        productOptionToken: Token<PRODUCT_OPTION>?,
        now: DateTime,
    ): DbFulfillmentProductVendorMatches {
        val vendorId = "${SimulatedFulfillmentVendorIds.PREFIX}${UUID.randomUUID()}"
        return dbFulfillmentProductVendorMatchesFactory.create(
            session = session,
            fulfillmentVendor = FulfillmentVendor.SHIPBOB,
            productToken = productToken,
            productOptionToken = productOptionToken,
            vendorProductId = vendorId,
            vendorInventoryId = vendorId,
            syncedAt = now,
        )
    }

    private fun loadCatalogOptions(brandToken: Token<BRAND>): List<CatalogProductOption> {
        return catalogProductsFetcher.fetchNonDeletedForBrand(brandToken.id)
            .asSequence()
            .flatMap { product ->
                product.options.asSequence()
                    .filter { it.lifecycleState != LifecycleState.SOFT_DELETED }
                    .mapNotNull { option ->
                        val optionToken = option.token?.toToken<PRODUCT_OPTION>() ?: return@mapNotNull null
                        CatalogProductOption(product = product, option = option, optionToken = optionToken)
                    }
            }
            .toList()
    }

    private fun findVendorMatches(
        optionTokens: Set<Token<PRODUCT_OPTION>>,
    ): Map<Token<PRODUCT_OPTION>, ProductVendorMatch> {
        if (optionTokens.isEmpty()) {
            return mapOf()
        }
        return transactor.callReplicaReadOnly { session ->
            FulfillmentProductVendorMatchesQueries.findByProductOptionTokens(
                session = session,
                productOptionTokens = optionTokens,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
            )
        }.mapNotNull { match -> match.productOptionToken?.let { it to match } }.toMap()
    }

    private fun rejectOverflowingQuantities(
        inventoryItems: List<FulfillmentSyncInventoryItem>,
        productByOptionToken: Map<Token<PRODUCT_OPTION>, Product>,
        inFlightCasesByMatchToken: Map<Token<FULFILLMENT_PRODUCT_VENDOR_MATCHES>, FulfillmentInFlightCases>?,
    ) {
        val overflowingOptionTokens = inventoryItems.mapNotNull { item ->
            val unitMultiplier = productByOptionToken[item.optionToken]?.unitMultiplier ?: return@mapNotNull null
            val effectiveCases = if (inFlightCasesByMatchToken == null) {
                item.inventoryItem.onHandQuantity
            } else {
                val inFlightCases = item.inFlightCases(inFlightCasesByMatchToken)
                FulfillmentOnHandCasesCalculator.onHandCases(item.inventoryItem, inFlightCases)
            }
            item.optionToken.takeIf { quantityOverflows(effectiveCases, unitMultiplier) }
        }
        requireRequest(overflowingOptionTokens.isEmpty()) {
            "$QUANTITY_OVERFLOW_MESSAGE: ${overflowingOptionTokens.joinToString { it.id }}"
        }
    }
}

private const val QUANTITY_OVERFLOW_MESSAGE =
    "quantity overflows when multiplied by unit multiplier"

private fun quantityOverflows(quantity: Long, unitMultiplier: Long): Boolean {
    return try {
        Math.multiplyExact(quantity, unitMultiplier)
        false
    } catch (_: ArithmeticException) {
        true
    }
}

private data class CatalogProductOption(
    val product: Product,
    val option: ProductOption,
    val optionToken: Token<PRODUCT_OPTION>,
)

private fun FulfillmentSyncInventoryItem.withVendorMatch(match: ProductVendorMatch?): FulfillmentSyncInventoryItem =
    copy(vendorMatchToken = match?.token, inventoryItem = inventoryItem.copy(vendorInventoryId = match?.vendorInventoryId.orEmpty()))

internal object SimulatedFulfillmentVendorIds {
    const val PREFIX = "sim-"

    fun isSimulated(vendorProductId: String, vendorInventoryId: String): Boolean =
        vendorProductId.startsWith(PREFIX) || vendorInventoryId.startsWith(PREFIX)
}
