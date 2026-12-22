package com.faire.catalogs.inventory

import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.service.CatalogProductFetcher
import com.faire.catalogs.products.service.ProductLifecycleStateManager
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test.inventory.getOptionInventories
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.proto.data.GetOptionInventoriesRequest
import com.faire.proto.data.Product.LifecycleState
import com.faire.proto.data.ProductVariation
import com.faire.proto.data.RequestPaginationData
import com.faire.proto.data.SortOrder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import com.faire.proto.data.GetOptionInventoriesRequest.State as InventoryTabState
import com.faire.proto.data.Product.State as ProductSaleState

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCT_PURCHASABILITY)
internal class GetOptionInventoriesEffectiveLifecycleStateTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var productLifecycleStateManager: ProductLifecycleStateManager

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var catalogProductFetcher: CatalogProductFetcher

    private lateinit var brandUser: BrandUserTester
    private lateinit var brand: BrandEvent

    @BeforeEach
    fun setUp() {
        brand = brandBuilderProvider.get().build()
        brandUser = brandUserTesterFactory.signUp(brand)
    }

    @Test
    fun `get option inventories exposes effective lifecycle state when product unpublished but option row still published`() {
        val product = productBuilderProvider.get()
            .setName("Multi option unpublished product")
            .addProductOption(
                productVariants = listOf(ProductVariation("Color", "Red")),
                brandCode = "SKU-RED",
            ) {
                lifecycleState(LifecycleState.PUBLISHED)
                state(ProductSaleState.SALES_PAUSED)
            }
            .addProductOption(
                productVariants = listOf(ProductVariation("Color", "Blue")),
                brandCode = "SKU-BLUE",
            ) {
                lifecycleState(LifecycleState.PUBLISHED)
                state(ProductSaleState.SALES_PAUSED)
            }
            .build(brand)

        productLifecycleStateManager.unpublish(product.token!!.toToken())

        transactor.callPrimary { session ->
            val dbProduct = catalogProductFetcher.findByToken(session, product.token!!.toToken())
            for (dbOption in dbProduct.getNonDeletedOptions()) {
                dbOption.states.lifecycleState = LifecycleState.PUBLISHED
                session.update(dbOption)
            }
        }

        val response = brandUser.getOptionInventories(
            GetOptionInventoriesRequest(
                paginationData = RequestPaginationData(pageNumber = 1, pageSize = 20),
                state = InventoryTabState.OUT_OF_STOCK,
                sortBy = GetOptionInventoriesRequest.SortBy.NAME,
                sortOrder = SortOrder.ASC,
            ),
        )

        assertThat(response.options).isEmpty()
    }
}
