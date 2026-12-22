package com.faire.catalogs.bulk_products.service

import com.faire.catalogs.bulk_products.persistence.queries.BrandCatalogExportQueries
import com.faire.catalogs.bulk_products.service.BrandCatalogPartitioner.Partition
import com.faire.catalogs.bulk_products.service.BulkExportInventoryReader
import com.faire.catalogs.bulk_products.service.BulkProductInventoryCountSourceResolver
import com.faire.catalogs.bulk_products.service.BulkProductsExportGenerator
import com.faire.catalogs.bulk_products.service.BulkProductsExportGenerator.SortBy.NAME_ASC
import com.faire.catalogs.bulk_products.service.CustomLeadTimeBounds
import com.faire.catalogs.bulk_products.service.CustomLeadTimeBoundsFetcher
import com.faire.catalogs.bulk_products.service.ExportProductFilters
import com.faire.catalogs.inventory.InventoryLocationManagedBy
import com.faire.catalogs.inventory.api.InventoryQuantitiesByLocationReader
import com.faire.catalogs.inventory.api.LocationInventoryQuantities
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.cache.WireAdapter
import com.faire.persistence.Transactor
import com.faire.product.ProductInformationEnhancer
import com.faire.products.inventory.InventoryQuantity
import com.faire.products.inventory.OptionInventoryKey
import com.faire.products.inventory.sumOrNullIfAllUntracked
import com.faire.proto.data.Product
import com.google.inject.assistedinject.Assisted
import com.google.inject.assistedinject.AssistedInject
import javax.annotation.Nullable

internal class BrandCatalogIterator @AssistedInject internal constructor(
    private val transactor: Transactor,
    private val wireAdapter: WireAdapter,
    private val productInformationEnhancer: ProductInformationEnhancer,
    private val bulkExportInventoryReader: BulkExportInventoryReader,
    private val customLeadTimeBoundsFetcher: CustomLeadTimeBoundsFetcher,
    private val bulkProductInventoryCountSourceResolver: BulkProductInventoryCountSourceResolver,
    private val inventoryQuantitiesByLocationReader: InventoryQuantitiesByLocationReader,
    @Assisted private val pageSize: Int,
    @Assisted private val exportFilters: ExportProductFilters,
    @Assisted private val sortBy: BulkProductsExportGenerator.SortBy,
    @Nullable @Assisted private val partition: Partition?, // Will only iterate over a chunk of a brand's catalog
) : Iterator<List<BrandCatalogIterator.CatalogProductInfo>> {

    // initializing nextPage is important so the first getLastLoadedProductId() call doesn't throw a NPE
    private var nextPage: List<CatalogProductInfo> = listOf()
    private var currentPage: Int = 1

    init {
        require(sortBy == NAME_ASC || partition == null) {
            "Partitioning can only be used in combination with NAME_ASC"
        }
        require(pageSize > 0) { "Page size must be greater than 0" }
        nextPage = loadNextPage()
    }

    override fun hasNext(): Boolean = nextPage.isNotEmpty()

    override fun next(): List<CatalogProductInfo> {
        // return early if we know there's no next page
        if (!hasNext()) throw NoSuchElementException()

        val page = nextPage
        nextPage = loadNextPage()
        return page
    }

    private fun loadNextPage(): List<CatalogProductInfo> {
        val page = transactor.callReplicaReadOnly { session ->
            val dbProducts = BrandCatalogExportQueries.findProducts(
                session = session,
                exportFilters = exportFilters,
                inventoryCountSource = bulkProductInventoryCountSourceResolver.resolveInSession(
                    session = session,
                    brandToken = exportFilters.brandToken,
                ),
                partition = partition,
                sortBy = sortBy,
                pageNumber = currentPage - 1,
                pageSize = pageSize,
            )
            currentPage += 1
            val products = wireAdapter.toWire(dbProducts)

            val enhancedProducts = products.map { product ->
                productInformationEnhancer.enhanceProductWithTranslationOverrides(
                    session = session,
                    product = product,
                )
            }

            val optionInventoryKeys = enhancedProducts.flatMap { product ->
                product.options.mapNotNull { option ->
                    val optionToken = option.token?.toToken<PRODUCT_OPTION>() ?: return@mapNotNull null
                    OptionInventoryKey(product.token!!.toToken(), optionToken)
                }
            }.toSet()
            val quantitiesByLocation = inventoryQuantitiesByLocationReader.getQuantitiesByLocationInSession(
                session = session,
                brandToken = exportFilters.brandToken,
                productOptionTokens = optionInventoryKeys.mapTo(mutableSetOf()) { it.optionToken },
            )
            LoadedPage(
                products = enhancedProducts,
                customLeadTimesByProductToken = customLeadTimeBoundsFetcher.getInSession(
                    session = session,
                    productTokens = dbProducts.map { it.token },
                ),
                brandManagedOnHands = getBrandManagedOnHands(quantitiesByLocation)
                    .keyedByOptionInventoryKey(optionInventoryKeys),
                faireManagedOnHands = getFaireManagedOnHands(quantitiesByLocation)
                    .keyedByOptionInventoryKey(optionInventoryKeys),
            )
        }
        val products = page.products

        val combinedAvailableQuantitiesByOptionToken = bulkExportInventoryReader.getCombinedAvailableUnits(products)

        val brandManagedOnHandsByProductToken = page.brandManagedOnHands.groupedByProductToken()
        val faireManagedOnHandsByProductToken = page.faireManagedOnHands.groupedByProductToken()

        return products.map { product ->
            val productToken = product.token?.toToken<PRODUCT>()
            CatalogProductInfo(
                product = product,
                brandManagedOnHandQuantitiesByToken = brandManagedOnHandsByProductToken[productToken] ?: mapOf(),
                faireManagedOnHandQuantitiesByToken = faireManagedOnHandsByProductToken[productToken] ?: mapOf(),
                combinedAvailableQuantitiesByToken = combinedAvailableQuantitiesByOptionToken,
                customLeadTime = page.customLeadTimesByProductToken[productToken],
            )
        }
    }

    private fun getBrandManagedOnHands(
        quantitiesByLocation: List<LocationInventoryQuantities>,
    ): Map<Token<PRODUCT_OPTION>, InventoryQuantity> {
        // The "On Hand Inventory" column is BRAND only, so skip Faire managed locations.
        return quantitiesByLocation
            .filter { it.managedBy != InventoryLocationManagedBy.FAIRE }
            .onHandsPerLocationByOptionToken()
            .mapValues { (optionToken, onHands) ->
                checkNotNull(onHands.singleOrNull()) {
                    "Expected one brand managed on hand for option $optionToken, found ${onHands.size}"
                }
            }
    }

    private fun getFaireManagedOnHands(
        quantitiesByLocation: List<LocationInventoryQuantities>,
    ): Map<Token<PRODUCT_OPTION>, InventoryQuantity> {
        // Each option's on-hand summed over the brand's FAIRE locations, untracked only if all of them are.
        return quantitiesByLocation
            .filter { it.managedBy == InventoryLocationManagedBy.FAIRE }
            .onHandsPerLocationByOptionToken()
            .mapValues { (_, onHands) -> InventoryQuantity.fromNullableLong(onHands.sumOrNullIfAllUntracked()) }
    }

    /** Collects each option's on-hand at every location in this list, one entry per location that has the option. */
    private fun List<LocationInventoryQuantities>.onHandsPerLocationByOptionToken():
        Map<Token<PRODUCT_OPTION>, List<InventoryQuantity>> {
        return flatMap { it.quantitiesByOption.entries }
            .groupBy(keySelector = { it.key }, valueTransform = { it.value.onHand })
    }

    /** Re-keys option token quantities by the page's [OptionInventoryKey]s, dropping options with no quantity. */
    private fun Map<Token<PRODUCT_OPTION>, InventoryQuantity>.keyedByOptionInventoryKey(
        optionInventoryKeys: Set<OptionInventoryKey>,
    ): Map<OptionInventoryKey, InventoryQuantity> {
        return optionInventoryKeys.mapNotNull { key -> this[key.optionToken]?.let { key to it } }.toMap()
    }

    /** Nests quantities by product token, then option token, the shape [CatalogProductInfo] takes. */
    private fun Map<OptionInventoryKey, InventoryQuantity>.groupedByProductToken():
        Map<Token<PRODUCT>, Map<Token<PRODUCT_OPTION>, InventoryQuantity>> {
        return entries
            .groupBy { it.key.productToken }
            .mapValues { (_, values) -> values.associate { it.key.optionToken to it.value } }
    }

    private data class LoadedPage(
        val products: List<Product>,
        val customLeadTimesByProductToken: Map<Token<PRODUCT>, CustomLeadTimeBounds>,
        val brandManagedOnHands: Map<OptionInventoryKey, InventoryQuantity>,
        val faireManagedOnHands: Map<OptionInventoryKey, InventoryQuantity>,
    )

    interface Factory {
        fun create(
            pageSize: Int,
            exportFilters: ExportProductFilters,
            sortBy: BulkProductsExportGenerator.SortBy,
            @Nullable partition: Partition?,
        ): BrandCatalogIterator
    }

    data class CatalogProductInfo(
        val product: Product,
        val brandManagedOnHandQuantitiesByToken: Map<Token<PRODUCT_OPTION>, InventoryQuantity>,
        val combinedAvailableQuantitiesByToken: Map<Token<PRODUCT_OPTION>, InventoryQuantity>,
        val faireManagedOnHandQuantitiesByToken: Map<Token<PRODUCT_OPTION>, InventoryQuantity> = mapOf(),
        val customLeadTime: CustomLeadTimeBounds? = null,
    )
}
