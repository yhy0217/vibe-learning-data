package com.faire.catalogs.products

import com.faire.api.isGrpcNotFound
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.proto.CatalogsRPCServiceClient
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test_scenario.CatalogsBrandAndRetailerAndAdminTestScenario
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.product.ProductBuilder
import com.faire.proto.data.ProductVariation
import com.faire.retailers.internal_service.InternalGetProductVariationLocalizedDataRequest
import com.faire.retailers.internal_service.InternalGetProductVariationLocalizedDataResponse
import com.faire.scenario.TestScenarioRunner
import com.google.inject.Provider
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

// This is the number of translations we add below in setLocalizedData.
private const val LANGUAGE_COUNT = 3

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class GetProductVariationLocalizedDataActionTest {
    @MiskTestModule
    private val module = Modules.combine(
        TestCatalogsAppModule,
        CatalogsRPCServiceClientTestModule,
    )

    @Inject
    private lateinit var catalogsRPCServiceClient: CatalogsRPCServiceClient

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var catalogsTestScenarioFactory: CatalogsBrandAndRetailerAndAdminTestScenario.Factory

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    private lateinit var brandUser: BrandUserTester
    private lateinit var brand: BrandEvent

    @BeforeEach
    fun setup() {
        val testScenario = testScenarioRunner.setup(catalogsTestScenarioFactory)
        brand = testScenario.brand
        brandUser = testScenario.brandUserTester
    }

    @Test
    fun `no variation map for product token throws`() {
        assertThatThrownBy {
            catalogsRPCServiceClient.getProductVariationMapLocalizedData(
                productToken = "p_faketoken",
                version = 0,
            )
        }.isGrpcNotFound()
    }

    @Test
    fun `requesting wrong version returns latest version and no entries`() {
        val product = productBuilderProvider.get()
            .addVariations("Size", "S", "M", "H")
            .build(brand)

        with(
            catalogsRPCServiceClient.getProductVariationMapLocalizedData(
                productToken = product.token!!,
                version = 10,
            ),
        ) {
            assertThat(productToken).isEqualTo(product.token)
            assertThat(version).isEqualTo(0L)
            assertThat(entries).isEmpty()
        }
    }

    @Test
    fun `get the localized data`() {
        val product = productBuilderProvider.get()
            .withVariations(
                listOf(
                    ProductVariation("Size", "S"),
                    ProductVariation("Size", "M"),
                    ProductVariation("Size", "L"),
                    ProductVariation("Color", "red"),
                    ProductVariation("Color", "blue"),
                ),
            )
            .build(brand)

        with(
            catalogsRPCServiceClient.getProductVariationMapLocalizedData(
                productToken = product.token!!,
                version = 0,
            ),
        ) {
            assertThat(productToken).isEqualTo(product.token)
            assertThat(version).isEqualTo(0L)
            assertThat(entries.map { it.name }).containsExactlyInAnyOrder("Size", "Color")

            val sizeEntry = entries.single { it.name == "Size" }
            assertThat(sizeEntry.translations).hasSize(LANGUAGE_COUNT)
            assertThat(sizeEntry.values.map { it.value_ }).containsExactlyInAnyOrder("S", "M", "L")
            assertThat(sizeEntry.values).allMatch { it.translations.size == LANGUAGE_COUNT }

            val colorEntry = entries.single { it.name == "Color" }
            assertThat(colorEntry.translations).hasSize(LANGUAGE_COUNT)
            assertThat(colorEntry.values.map { it.value_ }).containsExactlyInAnyOrder("red", "blue")
            assertThat(colorEntry.values).allMatch { it.translations.size == LANGUAGE_COUNT }
        }
    }
}

private fun CatalogsRPCServiceClient.getProductVariationMapLocalizedData(
    productToken: String,
    version: Long,
): InternalGetProductVariationLocalizedDataResponse {
    return GetProductVariationMapLocalizedData().executeBlocking(
        InternalGetProductVariationLocalizedDataRequest(
            productToken = productToken,
            version = version,
        ),
    )
}
