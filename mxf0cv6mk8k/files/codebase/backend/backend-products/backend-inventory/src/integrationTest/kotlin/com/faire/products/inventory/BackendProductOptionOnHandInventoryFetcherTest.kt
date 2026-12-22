package com.faire.products.inventory

import com.faire.catalogs.inventory.InventoryLocationManagedBy
import com.faire.catalogs.products.inventory.createFaireInventoryLocation
import com.faire.catalogs.products.inventory.resetFaireLocationOnHandInventory
import com.faire.catalogs.products.inventory.resetOnHandInventory
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.product.ProductBuilder
import com.faire.product.getDefaultOption
import com.faire.products.inventory.InventoryQuantity.Quantity
import com.faire.products.inventory.InventoryQuantity.Untracked
import com.faire.products.inventory.test_rule.InventoryFeatureTestModule
import com.faire.proto.data.Brand
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption
import com.faire.scenario.TestScenarioRunner
import com.faire.test.asserts.containsExactly
import com.faire.users.BrandUserTester
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.INVENTORY)
@MiskTest(startService = true)
internal class BackendProductOptionOnHandInventoryFetcherTest {
    @MiskTestModule
    val module = InventoryFeatureTestModule

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var backendProductOptionOnHandInventoryFetcher: BackendProductOptionOnHandInventoryFetcher

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var testScenarioFactory: BrandWithInventoryProductTestScenario.Factory

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    private lateinit var brandUser: BrandUserTester
    private lateinit var brand: Brand
    private lateinit var product: Product
    private lateinit var availableProductOption: ProductOption
    private lateinit var unavailableProductOption: ProductOption
    private lateinit var oversoldProductOption: ProductOption

    private lateinit var optionTokens: Set<Token<PRODUCT_OPTION>>

    @BeforeEach
    fun setUp() {
        val testScenario = testScenarioRunner.setup(testScenarioFactory)
        brandUser = testScenario.brandUser
        brand = testScenario.brand
        product = testScenario.product
        availableProductOption = testScenario.availableProductOption
        unavailableProductOption = testScenario.unavailableProductOption
        oversoldProductOption = testScenario.oversoldProductOption

        optionTokens = testScenario.optionTokens

        // Set up inventory using serviceEventFixture since ReplicationBasedProductBuilder doesn't handle availableUnits
        serviceEventFixture.resetOnHandInventory(
            brandToken = brand.token!!.toToken(),
            productToken = product.token!!.toToken(),
            productOptionToken = availableProductOption.token!!.toToken(),
            onHandQuantity = Quantity(10L),
        )

        serviceEventFixture.resetOnHandInventory(
            brandToken = brand.token!!.toToken(),
            productToken = product.token!!.toToken(),
            productOptionToken = unavailableProductOption.token!!.toToken(),
            onHandQuantity = Untracked,
        )

        serviceEventFixture.resetOnHandInventory(
            brandToken = brand.token!!.toToken(),
            productToken = product.token!!.toToken(),
            productOptionToken = oversoldProductOption.token!!.toToken(),
            onHandQuantity = Quantity(-10L),
        )
    }

    @Test
    fun `fetching on hand inventory by multiple product tokens`() {
        val otherProduct = productBuilderProvider.get().build(brand)
        serviceEventFixture.resetOnHandInventory(
            brandToken = brand.token!!.toToken(),
            productToken = otherProduct.token!!.toToken(),
            productOptionToken = otherProduct.getDefaultOption().token!!.toToken(),
            onHandQuantity = Quantity(20L),
        )

        assertThat(
            backendProductOptionOnHandInventoryFetcher.getByProductTokens(
                brandToken = brand.token!!.toToken(),
                productTokens = setOf(
                    product.token!!.toToken(),
                    otherProduct.token!!.toToken(),
                ),
            ),
        ).containsExactly(
            otherProduct.getDefaultOption().inventoryKey to Quantity(20L),
            availableProductOption.inventoryKey to Quantity(10L),
            unavailableProductOption.inventoryKey to Untracked,
            oversoldProductOption.inventoryKey to Quantity(-10L),
        )
    }

    @Test
    fun `fetching on hand inventory by product tokens chunks correctly`() {
        val otherProduct = productBuilderProvider.get().build(brand)
        serviceEventFixture.resetOnHandInventory(
            brandToken = brand.token!!.toToken(),
            productToken = otherProduct.token!!.toToken(),
            productOptionToken = otherProduct.getDefaultOption().token!!.toToken(),
            onHandQuantity = Quantity(20L),
        )
        val brandToken: Token<BRAND> = brand.token!!.toToken()
        val productTokens: Set<Token<PRODUCT>> = setOf(product.token!!.toToken(), otherProduct.token!!.toToken())
        val expected = arrayOf(
            otherProduct.getDefaultOption().inventoryKey to Quantity(20L),
            availableProductOption.inventoryKey to Quantity(10L),
            unavailableProductOption.inventoryKey to Untracked,
            oversoldProductOption.inventoryKey to Quantity(-10L),
        )

        // multiple chunks
        backendProductOptionOnHandInventoryFetcher.productTokensChunkSize = 1

        assertThat(
            backendProductOptionOnHandInventoryFetcher.getByProductTokens(brandToken, productTokens),
        ).containsExactly(*expected)

        // single chunk
        backendProductOptionOnHandInventoryFetcher.productTokensChunkSize = 20

        assertThat(
            backendProductOptionOnHandInventoryFetcher.getByProductTokens(brandToken, productTokens),
        ).containsExactly(*expected)
    }

    @Test
    fun `fetching on hand inventory per location reads each location`() {
        val brandToken: Token<BRAND> = brand.token!!.toToken()
        val productTokens = setOf<Token<PRODUCT>>(product.token!!.toToken())
        serviceEventFixture.createFaireInventoryLocation(brandToken)
        serviceEventFixture.resetFaireLocationOnHandInventory(
            brandToken = brandToken,
            productToken = product.token!!.toToken(),
            productOptionToken = availableProductOption.token!!.toToken(),
            onHandQuantity = Quantity(4L),
        )

        val faireLocationOnHands = backendProductOptionOnHandInventoryFetcher
            .getByProductTokensPerLocation(brandToken, productTokens)
            .single { it.managedBy == InventoryLocationManagedBy.FAIRE }
        assertThat(faireLocationOnHands.onHandsByOption)
            .containsExactly(availableProductOption.inventoryKey to Quantity(4L))
    }
}
