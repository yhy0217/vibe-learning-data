package com.faire.catalogs.products.inventory

import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.inventory.InventoryLocationManagedBy
import com.faire.catalogs.inventory.api.OnHandProductInventoryService
import com.faire.catalogs.inventory.persistence.queries.InventoryLocationQueries
import com.faire.catalogs.inventory.service.InventoryLocationService
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.products.createOrUpdatePrepackBatch
import com.faire.catalogs.products.inventory.service.ProductOptionUpdater
import com.faire.catalogs.products.perftest.SqlRecorder
import com.faire.catalogs.products.perftest.SqlRecorderModule
import com.faire.catalogs.products.perftest.SqlReport
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test.product.build
import com.faire.catalogs.test_scenario.CatalogsPrepackTestScenario
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.product.PrePackProductBuilder
import com.faire.product.ProductBuilder
import com.faire.product.ProductCreationSource
import com.faire.products.inventory.InventoryQuantity
import com.faire.proto.data.BatchUpdateProductCollectionsRequest
import com.faire.proto.data.Product
import com.faire.proto.data.ProductCollection
import com.faire.scenario.TestScenarioRunner
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private object ProductOptionUpdaterTestModule : KAbstractModule() {
    override fun configure() {
        install(TestCatalogsAppModule)
        install(SqlRecorderModule)
    }
}

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class ProductOptionUpdaterTest {
    @MiskTestModule
    private val module = ProductOptionUpdaterTestModule

    @Inject
    private lateinit var productOptionUpdater: ProductOptionUpdater

    @Inject
    private lateinit var sqlRecorder: SqlRecorder

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var testScenarioFactory: CatalogsPrepackTestScenario.Factory

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var prePackProductBuilderProvider: Provider<PrePackProductBuilder>

    @Inject
    private lateinit var inventoryLocationService: InventoryLocationService

    @Inject
    private lateinit var onHandProductInventoryService: OnHandProductInventoryService

    @Test
    fun `reads prepack items per product only for products with prepacks`() {
        val testScenario = testScenarioRunner.setup(testScenarioFactory)
        val draftPackProductToken = buildDraftPackProduct(testScenario.brandUser)
        val productTokens = listOf(
            testScenario.prepackProduct.token!!.toToken(),
            draftPackProductToken,
            buildProduct(testScenario.brand, Product.LifecycleState.PUBLISHED),
            buildProduct(testScenario.brand, Product.LifecycleState.PUBLISHED),
            buildProduct(testScenario.brand, Product.LifecycleState.PUBLISHED),
            buildProduct(testScenario.brand, Product.LifecycleState.DRAFT),
        )

        val report = updateAllOptionsOf(productTokens)

        assertThat(report.count("select product_collections")).isEqualTo(10)
        assertThat(findOptionStates(draftPackProductToken)).containsOnly(Product.State.SALES_PAUSED)
    }

    @Test
    fun `keeps the prepack sale state of products from every brand in one update`() {
        val testScenario = testScenarioRunner.setup(testScenarioFactory)
        val otherBrandUser = brandUserTesterFactory.signUp(brandBuilderProvider.get().build())
        val productTokens = listOf(
            buildDraftPackProduct(testScenario.brandUser),
            buildDraftPackProduct(otherBrandUser),
        )

        updateAllOptionsOf(productTokens)

        assertThat(productTokens.flatMap { findOptionStates(it) }).containsOnly(Product.State.SALES_PAUSED)
    }

    @Test
    fun `keeps an option in stock when only the Faire location has units`() {
        val brand = brandBuilderProvider.get().build()
        findOrCreateLocation(brand, InventoryLocationManagedBy.BRAND)
        findOrCreateLocation(brand, InventoryLocationManagedBy.FAIRE)
        val productToken = buildProduct(brand, Product.LifecycleState.PUBLISHED)

        resetOnHand(brand, productToken, faireOnHand = InventoryQuantity.Quantity.Zero)
        updateAllOptionsOf(listOf(productToken))
        assertThat(findOptionAvailabilities(productToken)).containsOnly(Product.BrandAvailability.OUT_OF_STOCK)

        resetOnHand(brand, productToken, faireOnHand = InventoryQuantity.Quantity(7))
        updateAllOptionsOf(listOf(productToken))

        assertThat(findOptionAvailabilities(productToken)).containsOnly(Product.BrandAvailability.IN_STOCK)
        assertThat(findOptionStates(productToken)).containsOnly(Product.State.FOR_SALE)
    }

    private fun buildProduct(brand: BrandEvent, lifecycleState: Product.LifecycleState): Token<PRODUCT> {
        return productBuilderProvider.get().setLifecycleState(lifecycleState).build(brand).token!!.toToken()
    }

    private fun buildDraftPackProduct(brandUser: BrandUserTester): Token<PRODUCT> {
        val (product, prepack) = prePackProductBuilderProvider.get()
            .setSizeVariations(mapOf("S" to 1, "M" to 2, "L" to 2, "XL" to 1))
            .build(brandUser)
        brandUser.createOrUpdatePrepackBatch(
            BatchUpdateProductCollectionsRequest(
                collectionsToCreateOrUpdate = listOf(prepack.copy(state = ProductCollection.State.DRAFT)),
            ),
        )
        return product.token!!.toToken()
    }

    private fun updateAllOptionsOf(productTokens: List<Token<PRODUCT>>): SqlReport {
        return transactor.callPrimary { session: WriteSession ->
            val updates = productTokens.flatMap { productToken ->
                ProductQueries.findByToken(session, productToken).getNonDeletedOptions()
                    .map { dbOption -> ProductOptionUpdater.ProductOptionUpdate(dbOption) }
            }
            sqlRecorder.recordOnCurrentThread {
                productOptionUpdater.updateProductOptions(session = session, updates = updates)
            }
        }
    }

    private fun findOrCreateLocation(brand: BrandEvent, managedBy: InventoryLocationManagedBy) {
        transactor.callPrimary { session ->
            InventoryLocationQueries.singleOrNullByBrandTokenAndManagedBy(
                session = session,
                brandToken = brand.token,
                managedBy = managedBy,
            ) ?: inventoryLocationService.create(
                session = session,
                brandToken = brand.token,
                brandShippingOriginToken = Token.generate(),
                managedBy = managedBy,
            )
        }
    }

    private fun resetOnHand(brand: BrandEvent, productToken: Token<PRODUCT>, faireOnHand: InventoryQuantity) {
        transactor.callPrimary { session ->
            val optionTokens = ProductQueries.findByToken(session, productToken).getNonDeletedOptions()
                .map { it.token }
            onHandProductInventoryService.resetMultiLocationOnHandUnitsInSession(
                session = session,
                brandToken = brand.token,
                productToken = productToken,
                faireLocationOnHand = optionTokens.associateWith { faireOnHand },
                brandLocationOnHand = optionTokens.associateWith { InventoryQuantity.Quantity.Zero },
                changeSource = ProductCreationSource.FULFILLED_BY_FAIRE_SOURCE,
            )
        }
    }

    private fun findOptionAvailabilities(productToken: Token<PRODUCT>): List<Product.BrandAvailability> {
        return transactor.callPrimaryReadOnly { session ->
            ProductQueries.findByToken(session, productToken).getNonDeletedOptions().map { it.brandAvailability }
        }
    }

    private fun findOptionStates(productToken: Token<PRODUCT>): List<Product.State> {
        return transactor.callPrimaryReadOnly { session ->
            ProductQueries.findByToken(session, productToken).getNonDeletedOptions().map { it.states.state }
        }
    }
}
