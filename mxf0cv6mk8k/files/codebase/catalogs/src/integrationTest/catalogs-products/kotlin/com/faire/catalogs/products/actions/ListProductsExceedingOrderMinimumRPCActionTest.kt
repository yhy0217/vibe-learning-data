package com.faire.catalogs.products.actions

import com.faire.api.isGrpcInvalidArgument
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.products.CatalogsRPCServiceClientTestModule
import com.faire.catalogs.proto.CatalogsRPCServiceClient
import com.faire.catalogs.proto.ListProductsExceedingOrderMinimumRequest
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.product.ProductBuilder
import com.faire.proto.data.Product
import com.faire.scenario.TestScenario
import com.faire.scenario.TestScenarioFactory
import com.faire.scenario.TestScenarioRunner
import com.google.inject.Provider
import com.google.inject.util.Modules
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class ListProductsExceedingOrderMinimumRPCActionTest {
    @MiskTestModule
    private val module = Modules.combine(
        TestCatalogsAppModule,
        CatalogsRPCServiceClientTestModule,
    )

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var testScenarioFactory: CatalogsListProductsExceedingOrderMinimumTestScenario.Factory

    @Inject
    private lateinit var catalogsRPCServiceClient: CatalogsRPCServiceClient

    private lateinit var brand: BrandEvent
    private lateinit var otherBrand: BrandEvent
    private lateinit var highMoqProduct: Product
    private lateinit var mediumMoqProduct: Product
    private lateinit var lowMoqProduct: Product
    private lateinit var otherBrandHighMoqProduct: Product

    @BeforeEach
    fun setup() {
        val testScenario = testScenarioRunner.setup(testScenarioFactory)
        brand = testScenario.brand
        otherBrand = testScenario.otherBrand
        highMoqProduct = testScenario.highMoqProduct
        mediumMoqProduct = testScenario.mediumMoqProduct
        lowMoqProduct = testScenario.lowMoqProduct
        otherBrandHighMoqProduct = testScenario.otherBrandHighMoqProduct
    }

    @Test
    fun `returns products whose dollar minimum exceeds the first-order minimum`() {
        val response = catalogsRPCServiceClient.ListProductsExceedingOrderMinimum().executeBlocking(
            ListProductsExceedingOrderMinimumRequest(
                brandToken = brand.token.id,
                firstOrderMinimum = moneyOf(100_00, USD),
            ),
        )

        assertThat(response.products.map { it.productToken }).containsExactly(highMoqProduct.token)
        assertThat(response.totalMatchingCount).isEqualTo(1)
        with(response.products.single()) {
            assertThat(minOrderQuantity).isEqualTo(6)
            assertThat(cheapestWholesaleUnitPrice).isEqualTo(moneyOf(20_00, USD))
            assertThat(productDollarMinimum).isEqualTo(moneyOf(120_00, USD))
            assertThat(gapAmount).isEqualTo(moneyOf(20_00, USD))
        }
        assertThat(response.products.map { it.productToken }).doesNotContain(
            mediumMoqProduct.token,
            lowMoqProduct.token,
        )
    }

    @Test
    fun `rejects a request without a brand token`() {
        assertThatThrownBy {
            catalogsRPCServiceClient.ListProductsExceedingOrderMinimum().executeBlocking(
                ListProductsExceedingOrderMinimumRequest(
                    firstOrderMinimum = moneyOf(100_00, USD),
                ),
            )
        }.isGrpcInvalidArgument("brandToken is required")
    }

    @Test
    fun `rejects a malformed brand token`() {
        assertThatThrownBy {
            catalogsRPCServiceClient.ListProductsExceedingOrderMinimum().executeBlocking(
                ListProductsExceedingOrderMinimumRequest(
                    brandToken = "not-a-brand-token",
                    firstOrderMinimum = moneyOf(100_00, USD),
                ),
            )
        }.isGrpcInvalidArgument("not-a-brand-token is not a valid BRAND token")
    }

    @Test
    fun `rejects a request without a first-order minimum`() {
        assertThatThrownBy {
            catalogsRPCServiceClient.ListProductsExceedingOrderMinimum().executeBlocking(
                ListProductsExceedingOrderMinimumRequest(
                    brandToken = brand.token.id,
                ),
            )
        }.isGrpcInvalidArgument("firstOrderMinimum is required")
    }

    @Test
    fun `rejects a negative first-order minimum amount`() {
        assertThatThrownBy {
            catalogsRPCServiceClient.ListProductsExceedingOrderMinimum().executeBlocking(
                ListProductsExceedingOrderMinimumRequest(
                    brandToken = brand.token.id,
                    firstOrderMinimum = moneyOf(-1, USD),
                ),
            )
        }.isGrpcInvalidArgument("firstOrderMinimum.amountCents must be non-negative")
    }

    @Test
    fun `rejects an invalid first-order minimum currency`() {
        assertThatThrownBy {
            catalogsRPCServiceClient.ListProductsExceedingOrderMinimum().executeBlocking(
                ListProductsExceedingOrderMinimumRequest(
                    brandToken = brand.token.id,
                    firstOrderMinimum = moneyOf(100_00, USD).copy(currency = "FOO"),
                ),
            )
        }.isGrpcInvalidArgument("firstOrderMinimum.currency is invalid")
    }

    @Test
    fun `accepts a lowercase first-order minimum currency`() {
        val response = catalogsRPCServiceClient.ListProductsExceedingOrderMinimum().executeBlocking(
            ListProductsExceedingOrderMinimumRequest(
                brandToken = brand.token.id,
                firstOrderMinimum = moneyOf(100_00, USD).copy(currency = "usd"),
            ),
        )

        assertThat(response.products.map { it.productToken }).containsExactly(highMoqProduct.token)
    }

    @Test
    fun `rejects a negative maxResults`() {
        assertThatThrownBy {
            catalogsRPCServiceClient.ListProductsExceedingOrderMinimum().executeBlocking(
                ListProductsExceedingOrderMinimumRequest(
                    brandToken = brand.token.id,
                    firstOrderMinimum = moneyOf(100_00, USD),
                    maxResults = -1,
                ),
            )
        }.isGrpcInvalidArgument("maxResults must be non-negative")
    }

    @Test
    fun `accepts maxResults above the documented maximum`() {
        val response = catalogsRPCServiceClient.ListProductsExceedingOrderMinimum().executeBlocking(
            ListProductsExceedingOrderMinimumRequest(
                brandToken = brand.token.id,
                firstOrderMinimum = moneyOf(100_00, USD),
                maxResults = 500,
            ),
        )

        assertThat(response.products.map { it.productToken }).containsExactly(highMoqProduct.token)
        assertThat(response.totalMatchingCount).isEqualTo(1)
    }

    @Test
    fun `scopes results to the requested brand token`() {
        val brandResponse = catalogsRPCServiceClient.ListProductsExceedingOrderMinimum().executeBlocking(
            ListProductsExceedingOrderMinimumRequest(
                brandToken = brand.token.id,
                firstOrderMinimum = moneyOf(100_00, USD),
            ),
        )
        val otherBrandResponse = catalogsRPCServiceClient.ListProductsExceedingOrderMinimum().executeBlocking(
            ListProductsExceedingOrderMinimumRequest(
                brandToken = otherBrand.token.id,
                firstOrderMinimum = moneyOf(100_00, USD),
            ),
        )

        assertThat(brandResponse.products.map { it.productToken }).containsExactly(highMoqProduct.token)
        assertThat(brandResponse.products.map { it.productToken }).doesNotContain(otherBrandHighMoqProduct.token)
        assertThat(otherBrandResponse.products.map { it.productToken }).containsExactly(otherBrandHighMoqProduct.token)
        assertThat(otherBrandResponse.products.map { it.productToken }).doesNotContain(highMoqProduct.token)
    }

    private class CatalogsListProductsExceedingOrderMinimumTestScenario(
        val brand: BrandEvent,
        val otherBrand: BrandEvent,
        val highMoqProduct: Product,
        val mediumMoqProduct: Product,
        val lowMoqProduct: Product,
        val otherBrandHighMoqProduct: Product,
    ) : TestScenario {
        @Singleton
        class Factory @Inject internal constructor(
            private val brandUserTesterFactory: BrandUserTester.Factory,
            private val brandBuilderProvider: Provider<BrandBuilder>,
            private val productBuilderProvider: Provider<ProductBuilder>,
        ) : TestScenarioFactory<CatalogsListProductsExceedingOrderMinimumTestScenario>() {
            override fun create(): CatalogsListProductsExceedingOrderMinimumTestScenario {
                val brand = brandBuilderProvider.get().build()
                brandUserTesterFactory.signUp(brand)
                val otherBrand = brandBuilderProvider.get().build()
                brandUserTesterFactory.signUp(otherBrand)
                val highMoqProduct = productBuilderProvider.get()
                    .setName("High MOQ")
                    .setUnitMultiplier(1)
                    .setMinOrderQuantity(6)
                    .build(brand)
                val mediumMoqProduct = productBuilderProvider.get()
                    .setName("Medium MOQ")
                    .setUnitMultiplier(1)
                    .setMinOrderQuantity(4)
                    .build(brand)
                val lowMoqProduct = productBuilderProvider.get()
                    .setName("Low MOQ")
                    .setUnitMultiplier(1)
                    .setMinOrderQuantity(2)
                    .build(brand)
                val otherBrandHighMoqProduct = productBuilderProvider.get()
                    .setName("Other Brand High MOQ")
                    .setUnitMultiplier(1)
                    .setMinOrderQuantity(6)
                    .build(otherBrand)
                return CatalogsListProductsExceedingOrderMinimumTestScenario(
                    brand = brand,
                    otherBrand = otherBrand,
                    highMoqProduct = highMoqProduct,
                    mediumMoqProduct = mediumMoqProduct,
                    lowMoqProduct = lowMoqProduct,
                    otherBrandHighMoqProduct = otherBrandHighMoqProduct,
                )
            }
        }
    }
}
