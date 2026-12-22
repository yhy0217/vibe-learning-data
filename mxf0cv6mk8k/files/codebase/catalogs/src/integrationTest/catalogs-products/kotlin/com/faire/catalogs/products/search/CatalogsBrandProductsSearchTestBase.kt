package com.faire.catalogs.products.search

import com.faire.brands.BrandEvent
import com.faire.catalogs.products.createProduct
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test_scenario.CatalogsBrandAndRetailerAndAdminTestScenario
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.product.ProductBuilder
import com.faire.product.assertLifecycleState
import com.faire.products.taxonomy.getTaxonomyTypeByEnglishName
import com.faire.proto.data.Image
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.Product.LifecycleState.UNPUBLISHED
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductVariationMap
import com.faire.proto.product.GetBrandProductsRequest.StateCategory
import com.faire.scenario.TestScenarioRunner
import com.faire.taxonomy.toTaxonomyType
import com.google.inject.Provider
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import java.util.concurrent.TimeUnit

@TagProductArea(ProductArea.PRODUCTS_API)
internal abstract class CatalogsBrandProductsSearchTestBase {

    @Inject
    protected lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    protected lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var testScenarioFactory: CatalogsBrandAndRetailerAndAdminTestScenario.Factory

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    protected lateinit var clock: TestClock

    protected lateinit var brand: BrandEvent
    protected lateinit var brandUser: BrandUserTester

    @BeforeEach
    open fun setUp() {
        val testScenario = testScenarioRunner.setup(testScenarioFactory)
        brand = testScenario.brand
        brandUser = testScenario.brandUserTester
    }

    protected fun assertOneOfEachResultCount(totalResultsByState: Map<String, Long>) {
        assertTotalResultsCounts(
            totalResultsByState = totalResultsByState,
            draft = 1,
            active = 1,
            inactive = 1,
            outOfStock = 1,
            backordered = 1,
        )
    }

    protected fun assertTotalResultsCounts(
        totalResultsByState: Map<String, Long>,
        draft: Long,
        active: Long,
        inactive: Long,
        outOfStock: Long,
        backordered: Long,
    ) {
        assertThat(totalResultsByState[StateCategory.DRAFT.toString()]).isEqualTo(draft)
        assertThat(totalResultsByState[StateCategory.ACTIVE.toString()]).isEqualTo(active)
        assertThat(totalResultsByState[StateCategory.INACTIVE.toString()]).isEqualTo(inactive)
        assertThat(totalResultsByState[StateCategory.OUT_OF_STOCK.toString()]).isEqualTo(outOfStock)
        assertThat(totalResultsByState[StateCategory.BACKORDERED.toString()]).isEqualTo(backordered)
        assertThat(totalResultsByState[StateCategory.PUBLISHED.toString()])
            .isEqualTo(active + outOfStock + backordered)
        assertThat(totalResultsByState[StateCategory.UNPUBLISHED.toString()]).isEqualTo(inactive)
    }

    protected fun productTemplate(
        name: String,
        lifecycleState: Product.LifecycleState,
        brandToken: Token<BRAND>,
    ): Product {
        return Product(
            brandToken = brandToken.id,
            name = name,
            lifecycleState = lifecycleState,
            variationMap = ProductVariationMap(),
            images = listOf(Image(url = "http://i/nf-sp.jpg")),
            unitMultiplier = 1,
            minOrderQuantity = 1,
            options =
            listOf(
                ProductOption(
                    lifecycleState = lifecycleState,
                    variations = listOf(),
                    wholesalePriceCents = 100L,
                    retailPriceCents = 200L,
                ),
            ),
            taxonomyType = serviceEventFixture.getTaxonomyTypeByEnglishName(name = "Coffee Beans").toTaxonomyType(),
        )
    }

    // be careful using this function to test sorting logic, plz consider the scenario that entities
    // have the same sorting value (take sorting by newScore as an example)
    protected fun makeTestProducts(createdWith: Product.CreatedWith? = null): TestProducts {
        val draft = brandUser.createProduct(
            productTemplate("Draft", Product.LifecycleState.DRAFT, brand.token),
        ).product!!
        draft.assertLifecycleState(Product.LifecycleState.DRAFT)
        clock.advance(1, TimeUnit.MINUTES)

        val active = brandUser.createProduct(
            productTemplate("Active", PUBLISHED, brand.token),
        ).product!!
        active.assertLifecycleState(PUBLISHED)
        clock.advance(1, TimeUnit.MINUTES)

        val inactive = brandUser.createProduct(
            productTemplate("Inactive", UNPUBLISHED, brand.token),
        ).product!!
        inactive.assertLifecycleState(UNPUBLISHED)
        clock.advance(1, TimeUnit.MINUTES)

        val outOfStock = brandUser.createProduct(
            productTemplate("Out of Stock", PUBLISHED, brand.token).let { product ->
                product.copy(
                    options = product.options.map { option -> option.copy(availableUnits = -1) },
                )
            },
        ).product!!
        outOfStock.assertLifecycleState(PUBLISHED, isSalesPaused = true, expectedBackorderDate = null)
        clock.advance(1, TimeUnit.MINUTES)

        val backorderedDateMillis = clock.currentDateTime().plusDays(20).millis
        val backordered = brandUser.createProduct(
            productTemplate("Backordered", PUBLISHED, brand.token).let { product ->
                product.copy(
                    options = product.options.map { option ->
                        option.copy(
                            state = Product.State.SALES_PAUSED,
                            backorderedUntilDate = backorderedDateMillis,
                        )
                    },
                )
            },
        ).product!!
        backordered.assertLifecycleState(PUBLISHED, isSalesPaused = true, expectedBackorderDate = backorderedDateMillis)
        clock.advance(1, TimeUnit.MINUTES)

        return TestProducts(
            draft = createdWith(draft, createdWith),
            active = createdWith(active, createdWith),
            inactive = createdWith(inactive, createdWith),
            outOfStock = createdWith(outOfStock, createdWith),
            backordered = createdWith(backordered, createdWith),
        )
    }

    protected fun createdWith(product: Product, createdWith: Product.CreatedWith?): Product {
        return product.copy(createdWith = createdWith)
    }

    protected class TestProducts(
        val draft: Product,
        val active: Product,
        val inactive: Product,
        val outOfStock: Product,
        val backordered: Product,
    )
}
