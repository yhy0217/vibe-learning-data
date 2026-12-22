package com.faire.catalogs.inventory.products

import com.faire.brands.BrandEvent
import com.faire.catalogs.inventory.api.ProductInventoryManager
import com.faire.catalogs.inventory.api.ProductOptionInventoryStatus
import com.faire.catalogs.inventory.products.endpoint.GetOptionInventoriesApiHelper
import com.faire.catalogs.inventory.service.InventoryServiceRouter
import com.faire.catalogs.persistence.entities.DbCatalogProductDormantStatus
import com.faire.catalogs.persistence.service.CatalogProductFetcher
import com.faire.catalogs.persistence.service.ProductOptionInventorySignalsWriter
import com.faire.catalogs.products.service.ProductLifecycleStateManager
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.inventory.InventoryProductOptionFixtures.inventoryOption
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.dataimport.ImportedEntityWriteEnforcer
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.core.session.TestSessionDataProvider
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.product.ProductCreationSource
import com.faire.products.inventory.InventoryQuantity
import com.faire.proto.data.GetOptionInventoriesRequest
import com.faire.proto.data.GetOptionInventoriesRequest.FilterBy
import com.faire.proto.data.GetOptionInventoriesResponse
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState.DRAFT
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.Product.LifecycleState.UNPUBLISHED
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductVariation
import com.faire.proto.data.RequestFilters.BooleanFilter
import com.faire.proto.data.RequestPaginationData
import com.google.inject.Provider
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class OptionInventoryComponentTestFixture @Inject constructor(
    private val getOptionInventoriesApiHelper: GetOptionInventoriesApiHelper,
    private val actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider,
    private val sessionDataProvider: TestSessionDataProvider,
    private val brandBuilderProvider: Provider<BrandBuilder>,
    private val productBuilderProvider: Provider<ProductBuilder>,
    private val productInventoryManager: ProductInventoryManager,
    private val productLifecycleStateManager: ProductLifecycleStateManager,
    private val catalogProductFetcher: CatalogProductFetcher,
    private val importedEntityWriteEnforcer: ImportedEntityWriteEnforcer,
    private val transactor: Transactor,
    private val inventoryServiceRouter: InventoryServiceRouter,
    private val clock: TestClock,
) {
    fun seedBrandAndSignIn(): BrandEvent {
        val brand = brandBuilderProvider.get().build()
        signInAs(brand)
        return brand
    }

    fun signInAs(brand: BrandEvent) {
        sessionDataProvider.setBrandUser(brandToken = brand.token)
    }

    fun getOptionInventories(request: GetOptionInventoriesRequest): GetOptionInventoriesResponse =
        actionScopedRequestInformationProvider.enteringActionScope {
            getOptionInventoriesApiHelper.getOptionInventories(request)
        }

    fun getOptionInventories(
        state: GetOptionInventoriesRequest.State? = null,
        query: String? = null,
        optionLifecycleStates: List<Product.LifecycleState> = listOf(),
        effectiveLifecycleState: Product.LifecycleState? = null,
        lowActivityProductsFilter: BooleanFilter? = null,
    ): GetOptionInventoriesResponse = getOptionInventories(
        GetOptionInventoriesRequest(
            state = state,
            query = query,
            optionLifecycleStates = optionLifecycleStates,
            effectiveLifecycleState = effectiveLifecycleState,
            lowActivityProductsFilter = lowActivityProductsFilter,
        ),
    )

    fun updateOnHandInventory(product: Product, quantity: Long) {
        productInventoryManager.updateOnHandInventory(
            productToken = product.token!!.toToken(),
            quantities = mapOf(
                product.options.single().token!!.toToken<PRODUCT_OPTION>() to InventoryQuantity.Quantity(quantity),
            ),
        )
    }

    fun resetOnHand(
        productToken: String,
        productOptionToken: String,
        onHandQuantity: InventoryQuantity,
    ) {
        transactor.callPrimary { session ->
            inventoryServiceRouter.resetOnHandUnits(
                session = session,
                changeSource = ProductCreationSource.SHOP_INTEGRATION_SOURCE,
                productToken = productToken.toToken(),
                quantitiesByProductOptionToken = mapOf(productOptionToken.toToken<PRODUCT_OPTION>() to onHandQuantity),
            )
        }
    }

    fun resetCommitted(
        productToken: String,
        productOptionToken: String,
        commitedQuantity: InventoryQuantity.Quantity,
    ) {
        transactor.callPrimary { session ->
            inventoryServiceRouter.resetCommittedUnits(
                session = session,
                changeSource = ProductCreationSource.ORDER_MANAGEMENT_SOURCE,
                productToken = productToken.toToken(),
                quantitiesByProductOptionToken = mapOf(productOptionToken.toToken<PRODUCT_OPTION>() to commitedQuantity),
            )
        }
    }

    fun upsertInventorySignal(
        productOptionToken: String,
        inventoryStatus: ProductOptionInventoryStatus,
    ) {
        transactor.callPrimary { session ->
            ProductOptionInventorySignalsWriter.upsert(
                session = session,
                productOptionToken = productOptionToken.toToken(),
                inventoryStatus = inventoryStatus,
                isSellingFast = false,
            )
        }
    }

    fun markProductDormantEligible(productToken: Token<PRODUCT>) {
        importedEntityWriteEnforcer.allowImportedEntityWrites {
            transactor.callPrimary { session ->
                session.save(
                    DbCatalogProductDormantStatus(
                        productToken = productToken,
                        isDormantEligible = true,
                        computedAt = clock.currentDateTime(),
                    ),
                )
            }
        }
    }

    fun buildProductWithOptions(
        brand: BrandEvent,
        name: String,
        optionCodes: List<String>,
        lifecycleState: Product.LifecycleState = PUBLISHED,
    ): Product = productBuilderProvider.get()
        .setName(name)
        .setProductOptions(
            optionCodes.map { code ->
                ProductOption(
                    variations = listOf(ProductVariation("Color", code)),
                    brandCode = code,
                )
            },
        )
        .setLifecycleState(lifecycleState)
        .build(brand)

    fun createTestProduct(brand: BrandEvent): Product {
        return productBuilderProvider.get()
            .setName("p1")
            .setProductOptions(
                listOf(
                    ProductOption(
                        variations = listOf(ProductVariation("color", "Red")),
                        lifecycleState = PUBLISHED,
                        availableUnits = 0,
                        brandAvailability = Product.BrandAvailability.OUT_OF_STOCK,
                    ),
                    ProductOption(
                        variations = listOf(ProductVariation("color", "Blue")),
                        lifecycleState = PUBLISHED,
                        availableUnits = 1,
                        brandAvailability = Product.BrandAvailability.IN_STOCK,
                    ),
                    ProductOption(
                        variations = listOf(ProductVariation("color", "Yellow")),
                        lifecycleState = PUBLISHED,
                        availableUnits = 0,
                        brandAvailability = Product.BrandAvailability.OUT_OF_STOCK,
                    ),
                    ProductOption(
                        variations = listOf(ProductVariation("color", "Black")),
                        lifecycleState = PUBLISHED,
                        availableUnits = 15,
                        brandAvailability = Product.BrandAvailability.IN_STOCK,
                    ),
                ),
            )
            .build(brand)
    }

    fun setupDraftAndPublishedProductsForOptionLifecycleStatesTest(brand: BrandEvent): Product {
        val draftProduct = productBuilderProvider.get()
            .setName("draft candles")
            .setLifecycleState(DRAFT)
            .setProductOptions(
                listOf(
                    ProductOption(
                        variations = listOf(ProductVariation("val", "1")),
                        lifecycleState = DRAFT,
                        brandCode = "DRAFT-SKU-1",
                    ),
                    ProductOption(
                        variations = listOf(ProductVariation("val", "2")),
                        lifecycleState = DRAFT,
                        brandCode = "DRAFT-SKU-2",
                    ),
                ),
            )
            .build(brand)

        productBuilderProvider.get()
            .setName("published candles")
            .setProductOptions(
                listOf(
                    ProductOption(
                        variations = listOf(ProductVariation("val", "1")),
                        lifecycleState = PUBLISHED,
                        brandCode = "PUBLISHED-SKU-1",
                    ),
                ),
            )
            .build(brand)

        return draftProduct
    }

    fun setupPublishedOptionUnderUnpublishedParent(brand: BrandEvent) {
        val unpublishedParentProduct = productBuilderProvider.get()
            .setName("unpublished parent published for-sale option")
            .setProductOptions(
                listOf(
                    ProductOption(
                        variations = listOf(ProductVariation("val", "1")),
                        lifecycleState = PUBLISHED,
                        brandCode = "UNDER-UNPUBLISHED-PARENT",
                    ),
                ),
            )
            .build(brand)

        unpublishKeepingOptionsPublished(unpublishedParentProduct, optionState = null)
    }

    fun setupNotPurchasablePublishedOptionUnderUnpublishedParent(brand: BrandEvent) {
        val unpublishedParentProduct = productBuilderProvider.get()
            .setName("unpublished parent published oos option")
            .addProductOption(
                productVariants = listOf(ProductVariation("val", "1")),
                brandCode = "UNDER-UNPUBLISHED-PARENT-OOS",
            ) {
                lifecycleState(PUBLISHED)
                state(Product.State.SALES_PAUSED)
                availableUnits(-1L)
            }
            .build(brand)

        unpublishKeepingOptionsPublished(unpublishedParentProduct, optionState = Product.State.SALES_PAUSED)
    }

    fun unpublishKeepingOptionsPublished(product: Product, optionState: Product.State?) {
        productLifecycleStateManager.unpublish(product.token!!.toToken())
        transactor.callPrimary { session ->
            val dbProduct = catalogProductFetcher.findByToken(session, product.token!!.toToken())
            for (dbOption in dbProduct.getNonDeletedOptions()) {
                dbOption.states.lifecycleState = PUBLISHED
                if (optionState != null) {
                    dbOption.states.state = optionState
                }
                session.update(dbOption)
            }
        }
    }

    fun setupDormantAndActiveOutOfStockProducts(brand: BrandEvent) {
        val dormantProduct = productBuilderProvider.get()
            .setName("dormant out of stock product")
            .setProductOptions(
                listOf(inventoryOption("DORMANT-OOS", PUBLISHED, Product.BrandAvailability.OUT_OF_STOCK)),
            )
            .build(brand)
        productBuilderProvider.get()
            .setName("active out of stock product")
            .setProductOptions(
                listOf(inventoryOption("ACTIVE-OOS", PUBLISHED, Product.BrandAvailability.OUT_OF_STOCK)),
            )
            .build(brand)
        markProductDormantEligible(dormantProduct.token!!.toToken<PRODUCT>())
    }

    fun setupPublishedAndUnpublishedOptions(brand: BrandEvent) {
        productBuilderProvider.get()
            .setName("published and unpublished candles")
            .setProductOptions(
                listOf(
                    inventoryOption("PUB-IN", PUBLISHED, Product.BrandAvailability.IN_STOCK),
                    inventoryOption("PUB-OOS", PUBLISHED, Product.BrandAvailability.OUT_OF_STOCK),
                    inventoryOption("UNPUB-IN", UNPUBLISHED, Product.BrandAvailability.IN_STOCK),
                    inventoryOption("UNPUB-OOS", UNPUBLISHED, Product.BrandAvailability.OUT_OF_STOCK),
                ),
            )
            .build(brand)
    }
}

internal fun lowStockInventoryRequest(
    pageNumber: Long = 1,
    pageSize: Long = 50,
): GetOptionInventoriesRequest = GetOptionInventoriesRequest(
    paginationData = RequestPaginationData(pageNumber = pageNumber, pageSize = pageSize),
    filterBy = FilterBy.LOW_STOCK,
)
