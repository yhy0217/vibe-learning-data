package com.faire.catalogs.products.search.listeners

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.inventory.persistence.queries.ProductOptionLocationOnHandInventoryUnitQueries
import com.faire.catalogs.products.search.indexer.FakeBrandProductSearchIndexWork
import com.faire.catalogs.products.updateProduct
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test.inventory.OrderInventoryTestUtils
import com.faire.catalogs.test_scenario.CatalogsBrandProductAdminTestScenario
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.fieldmask.FieldMaskBuilder
import com.faire.core.protos.toBrandProductUpdate
import com.faire.persistence.Transactor
import com.faire.product.BrandFacingProductSearchSettings.ENABLED_BRAND_FACING_PRODUCT_SEARCH_SYNC_SOURCES
import com.faire.product.name
import com.faire.products.inventory.InventoryQuantity
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.Product.State.FOR_SALE
import com.faire.proto.data.ProductVariation
import com.faire.proto.data.ProductVariationMap
import com.faire.proto.product.BrandProductOptionUpdate
import com.faire.proto.product.BrandProductUpdate
import com.faire.scenario.TestScenarioRunner
import com.faire.settings.SettingsMutator
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_PORTAL_SEARCH)
internal class CatalogProductInventoryUnitEventListenerTest {
    @MiskTestModule
    private val module = FakeBrandProductSearchIndexWork.overriding(TestCatalogsAppModule)

    @Inject
    private lateinit var brandProductSearchIndexWork: FakeBrandProductSearchIndexWork

    @Inject
    private lateinit var testScenarioFactory: CatalogsBrandProductAdminTestScenario.Factory

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var orderInventoryTestUtils: OrderInventoryTestUtils

    @Inject
    private lateinit var transactor: Transactor

    private lateinit var brandUserTester: BrandUserTester
    private lateinit var product: BrandProductUpdate
    private lateinit var productToken: Token<PRODUCT>
    private lateinit var productOptionToken: Token<PRODUCT_OPTION>
    private lateinit var productOption: BrandProductOptionUpdate

    @BeforeEach
    fun setup() {
        settingsMutator.writeSingleValue(ENABLED_BRAND_FACING_PRODUCT_SEARCH_SYNC_SOURCES, listOf())

        val testScenario = testScenarioRunner.setup(testScenarioFactory)
        brandUserTester = testScenario.brandUserTester
        product = testScenario.product.toBrandProductUpdate()
        productToken = product.token!!.toToken()
        productOption = product.options.first()
        productOptionToken = productOption.token!!.toToken()

        product = brandUserTester.updateProduct(
            product.copy(
                updateMask = FieldMaskBuilder.build(BrandProductUpdate::options, BrandProductUpdate::variationMap),
                variationMap = ProductVariationMap(
                    entries = listOf(
                        ProductVariationMap.Entry(
                            name = "default",
                            values = listOf("a", "b"),
                        ),
                    ),
                ),
                options = listOf(
                    productOption.copy(
                        updateMask = FieldMaskBuilder.build(BrandProductOptionUpdate::variations),
                        variations = listOf(ProductVariation("default", "a")),
                    ),
                    productOption.copy(
                        token = null,
                        lifecycleState = PUBLISHED,
                        state = FOR_SALE,
                        variations = listOf(ProductVariation("default", "b")),
                    ),
                ),
            ),
        ).product!!.toBrandProductUpdate()

        productOption = product.options.single { it.name() == "a" }

        brandProductSearchIndexWork.reset()
    }

    @Test
    @RunJobs
    fun `creating a product option triggers an update event`() {
        brandUserTester.updateProduct(
            product.copy(
                updateMask = FieldMaskBuilder.build(BrandProductUpdate::options, BrandProductUpdate::variationMap),
                variationMap = product.variationMap!!.copy(
                    entries = listOf(
                        product.variationMap!!.entries.single().copy(
                            values = listOf("a", "b", "c"),
                        ),
                    ),
                ),
                options = product.options + productOption.copy(
                    token = null,
                    lifecycleState = PUBLISHED,
                    state = FOR_SALE,
                    variations = listOf(ProductVariation("default", "c")),
                ),
            ),
        )

        // The new option carries no inventory, so the async listener only sees the option insert and nothing
        // recomputes inventory signals. A synchronous source would instead refresh in-request, which the routing tests
        // cover.
        assertThat(brandProductSearchIndexWork.refreshedProducts()).containsExactly(productToken)
    }

    @Test
    @RunJobs
    fun `available replicated on hand count triggers an update event`() {
        orderInventoryTestUtils.resetOnHandUnits(productOptionToken, InventoryQuantity.Quantity(10))

        assertThat(brandProductSearchIndexWork.refreshedProducts()).contains(productToken)
    }

    @Test
    @RunJobs
    fun `available replicated committed count triggers an update event`() {
        orderInventoryTestUtils.resetCommittedUnits(productOptionToken, 3L)

        assertThat(brandProductSearchIndexWork.refreshedProducts()).contains(productToken)
    }

    @Test
    @RunJobs
    fun `location on hand count change triggers an update event through the available row`() {
        orderInventoryTestUtils.resetOnHandUnits(productOptionToken, InventoryQuantity.Quantity(5))
        brandProductSearchIndexWork.reset()

        transactor.callPrimary { session ->
            ProductOptionLocationOnHandInventoryUnitQueries
                .findByProductOptionToken(session, productOptionToken)
                .single()
                .onHandUnits = InventoryQuantity.Quantity(10)
        }

        assertThat(brandProductSearchIndexWork.refreshedProducts()).contains(productToken)
    }
}
