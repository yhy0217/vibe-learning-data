package com.faire.catalogs.products.search.indexer

import com.faire.backfila.client.BackfillConfig
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsRealElasticsearchModule
import com.faire.catalogs.products.deleteProduct
import com.faire.catalogs.products.search.CatalogsElasticsearchTestHelper
import com.faire.catalogs.products.search.indexer.backfill.BrandProductSearchIndexBackfill
import com.faire.catalogs.products.search.indexer.backfill.BrandProductSearchIndexBackfill.Parameters
import com.faire.catalogs.products.updateProduct
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.toBrandProductOptionUpdate
import com.faire.core.protos.toBrandProductUpdate
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.proto.data.Product
import com.faire.scenario.TestScenario
import com.faire.scenario.TestScenarioFactory
import com.faire.scenario.TestScenarioRunner
import com.faire.vendor.elastic.elasticsearch.CoreTestElasticsearchIndexCreationModule
import com.google.inject.Provider
import com.google.inject.util.Modules
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = false)
@TagProductArea(ProductArea.BRAND_PORTAL_SEARCH)
internal class BrandProductSearchIndexBackfillComponentTest {
    @MiskTestModule
    private val module = Modules.combine(
        CoreTestElasticsearchIndexCreationModule,
        TestCatalogsRealElasticsearchModule,
    )

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var brandAndThreeProductTestScenarioFactory: BrandAndThreeProductTestScenario.Factory

    @Inject
    private lateinit var catalogsElasticsearchTestHelper: CatalogsElasticsearchTestHelper

    @Inject
    private lateinit var backfill: BrandProductSearchIndexBackfill

    private lateinit var brand1: BrandEvent
    private lateinit var brandUser1: BrandUserTester
    private lateinit var brand2: BrandEvent
    private lateinit var product1: Product
    private lateinit var product2: Product
    private lateinit var product3: Product
    private lateinit var product4: Product

    @BeforeEach
    fun setup() {
        val testScenario = testScenarioRunner.setup(brandAndThreeProductTestScenarioFactory)
        brand1 = testScenario.brand1
        brandUser1 = testScenario.brandUser1
        brand2 = testScenario.brand2
        product1 = testScenario.product1
        product2 = testScenario.product2
        product3 = testScenario.product3
        product4 = testScenario.product4
    }

    @Test
    fun `backfill with no filters indexes every non-deleted product`() {
        assertThat(catalogsElasticsearchTestHelper.searchProducts()).isEmpty()

        runBackfillViaCriteria(backfillConfig(dryRun = true))
        assertThat(catalogsElasticsearchTestHelper.searchProducts()).isEmpty()

        runBackfillViaCriteria(backfillConfig(dryRun = false))
        assertThat(catalogsElasticsearchTestHelper.searchProducts()).hasSize(4)
    }

    @Test
    fun `backfill with product token parameters indexes only the specified products`() {
        assertThat(catalogsElasticsearchTestHelper.searchProducts()).isEmpty()

        runBackfillViaCriteria(
            backfillConfig(
                productTokens = "${product1.token!!}, ${product3.token!!}",
                dryRun = true,
            ),
        )
        assertThat(catalogsElasticsearchTestHelper.searchProducts()).isEmpty()

        runBackfillViaCriteria(
            backfillConfig(
                productTokens = "${product1.token!!}, ${product3.token!!}",
                dryRun = false,
            ),
        )

        assertThat(catalogsElasticsearchTestHelper.searchProducts()).extracting<String> { it.id }
            .containsExactlyInAnyOrder(product1.token!!, product3.token!!)
    }

    @Test
    fun `backfill with brand token parameters indexes only that brand's products`() {
        assertThat(catalogsElasticsearchTestHelper.searchProducts()).isEmpty()

        runBackfillViaCriteria(backfillConfig(brandTokens = "${brand2.token}", dryRun = true))
        assertThat(catalogsElasticsearchTestHelper.searchProducts()).isEmpty()

        runBackfillViaCriteria(backfillConfig(brandTokens = "${brand2.token}", dryRun = false))

        assertThat(catalogsElasticsearchTestHelper.searchProducts()).extracting<String> { it.id }
            .containsExactlyInAnyOrder(product3.token!!, product4.token!!)
    }

    @Test
    fun `backfill with product and brand token parameters indexes their intersection`() {
        assertThat(catalogsElasticsearchTestHelper.searchProducts()).isEmpty()

        runBackfillViaCriteria(
            backfillConfig(
                productTokens = "${product1.token!!}, ${product3.token!!}",
                brandTokens = "${brand2.token}",
                dryRun = true,
            ),
        )
        assertThat(catalogsElasticsearchTestHelper.searchProducts()).isEmpty()

        runBackfillViaCriteria(
            backfillConfig(
                productTokens = "${product1.token!!}, ${product3.token!!}",
                brandTokens = "${brand2.token}",
                dryRun = false,
            ),
        )

        assertThat(catalogsElasticsearchTestHelper.searchProducts()).extracting<String> { it.id }
            .containsExactlyInAnyOrder(product3.token!!)
    }

    @Test
    fun `backfill with an update scope only refreshes that scope`() {
        runBackfillViaCriteria(backfillConfig(dryRun = false))

        brandUser1.updateProduct(
            product = product1.toBrandProductUpdate().copy(
                name = "Updated Name",
                options = listOf(
                    product1.options.first().toBrandProductOptionUpdate().copy(
                        availableUnits = 100L,
                    ),
                ),
            ),
        )

        runBackfillViaCriteria(
            backfillConfig(updateScope = IndexUpdateRequest.UpdateScope.INVENTORY_UNITS.name, dryRun = true),
        )

        with(catalogsElasticsearchTestHelper.searchProducts().single { it.id == product1.token!! }.document) {
            assertThat(name).isEqualTo(product1.name)
            assertThat(totalOnHandQuantity).isNull()
        }

        runBackfillViaCriteria(
            backfillConfig(updateScope = IndexUpdateRequest.UpdateScope.INVENTORY_UNITS.name, dryRun = false),
        )

        with(catalogsElasticsearchTestHelper.searchProducts().single { it.id == product1.token!! }.document) {
            assertThat(name).isEqualTo(product1.name) // out of scope for INVENTORY_UNITS
            assertThat(totalOnHandQuantity).isEqualTo(100L)
        }
    }

    @Test
    fun `backfill skips deleted products by default`() {
        assertThat(catalogsElasticsearchTestHelper.searchProducts()).isEmpty()

        brandUser1.deleteProduct(product1.token!!)

        runBackfillViaCriteria(
            backfillConfig(
                productTokens = "${product1.token!!}, ${product2.token!!}",
                dryRun = false,
            ),
        )

        assertThat(catalogsElasticsearchTestHelper.searchProducts()).extracting<String> { it.id }
            .containsExactlyInAnyOrder(product2.token!!)
    }

    @Test
    fun `backfill with includeDeleted=true processes deleted products for unindexing`() {
        runBackfillViaCriteria(
            backfillConfig(
                productTokens = "${product1.token!!}, ${product2.token!!}",
                dryRun = false,
            ),
        )

        assertThat(catalogsElasticsearchTestHelper.searchProducts()).extracting<String> { it.id }
            .containsExactlyInAnyOrder(product1.token!!, product2.token!!)

        brandUser1.deleteProduct(product1.token!!)

        runBackfillViaCriteria(
            backfillConfig(
                productTokens = "${product1.token!!}, ${product2.token!!}",
                includeDeleted = true,
                dryRun = false,
            ),
        )

        val remainingProducts = catalogsElasticsearchTestHelper.searchProducts()
        assertThat(remainingProducts).hasSize(1)
        assertThat(remainingProducts[0].id).isEqualTo(product2.token!!)
    }

    @Test
    fun `backfill with invalid product tokens skips them`() {
        assertThat(catalogsElasticsearchTestHelper.searchProducts()).isEmpty()

        runBackfillViaCriteria(
            backfillConfig(productTokens = "p_not_a_real_token,${product1.token!!}", dryRun = false),
        )

        assertThat(catalogsElasticsearchTestHelper.searchProducts()).hasSize(1)
    }

    @Test
    fun `backfill with invalid brand tokens skips them`() {
        assertThat(catalogsElasticsearchTestHelper.searchProducts()).isEmpty()

        runBackfillViaCriteria(
            backfillConfig(brandTokens = "b_not_a_real_token,${brand1.token.id}", dryRun = false),
        )

        assertThat(catalogsElasticsearchTestHelper.searchProducts()).hasSize(2)
    }

    private fun runBackfillViaCriteria(config: BackfillConfig<Parameters>) {
        val keys = transactor.callReplicaReadOnly { session ->
            backfill.backfillCriteria(session, config).list().map { it.token }
        }
        backfill.runBatch(keys, config)
    }

    private fun backfillConfig(
        productTokens: String? = null,
        brandTokens: String? = null,
        updateScope: String? = null,
        includeDeleted: Boolean = false,
        dryRun: Boolean = false,
    ): BackfillConfig<Parameters> {
        return BackfillConfig(
            parameters = Parameters(
                productTokens = productTokens,
                brandTokens = brandTokens,
                updateScope = updateScope,
                includeDeleted = includeDeleted,
            ),
            parametersMap = mapOf(),
            dryRun = dryRun,
            backfillId = "brand-product-search-index-backfill-component-test",
        )
    }

    class BrandAndThreeProductTestScenario(
        val brand1: BrandEvent,
        val brandUser1: BrandUserTester,
        val brand2: BrandEvent,
        val product1: Product,
        val product2: Product,
        val product3: Product,
        val product4: Product,
    ) : TestScenario {
        @Singleton
        class Factory @Inject internal constructor(
            private val brandBuilderProvider: Provider<BrandBuilder>,
            private val brandUserTesterFactory: BrandUserTester.Factory,
            private val productBuilderProvider: Provider<ProductBuilder>,
        ) : TestScenarioFactory<BrandAndThreeProductTestScenario>() {
            override fun create(): BrandAndThreeProductTestScenario {
                val brand1 = brandBuilderProvider.get().build()
                val brand2 = brandBuilderProvider.get().build()

                return BrandAndThreeProductTestScenario(
                    brand1 = brand1,
                    brandUser1 = brandUserTesterFactory.signUp(brand1),
                    brand2 = brand2,
                    product1 = productBuilderProvider.get().build(brand1),
                    product2 = productBuilderProvider.get().build(brand1),
                    product3 = productBuilderProvider.get().build(brand2),
                    product4 = productBuilderProvider.get().build(brand2),
                )
            }
        }
    }
}
