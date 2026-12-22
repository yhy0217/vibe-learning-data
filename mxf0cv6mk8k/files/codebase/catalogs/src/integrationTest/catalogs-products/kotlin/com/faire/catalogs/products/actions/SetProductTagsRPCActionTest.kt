package com.faire.catalogs.products.actions

import com.faire.api.isGrpcInvalidArgument
import com.faire.api.isGrpcNotFound
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.products.CatalogsRPCServiceClientTestModule
import com.faire.catalogs.products.getAssociatedBrandProductTags
import com.faire.catalogs.proto.CatalogsRPCServiceClient
import com.faire.catalogs.proto.SetProductTagsRequest
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test.test_scenario.BrandWithProductTestScenario
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.Product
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

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class SetProductTagsRPCActionTest {
    @MiskTestModule
    private val module = Modules.combine(
        TestCatalogsAppModule,
        CatalogsRPCServiceClientTestModule,
    )

    @Inject
    private lateinit var catalogsRPCServiceClient: CatalogsRPCServiceClient

    @Inject
    private lateinit var testScenarioFactory: BrandWithProductTestScenario.Factory

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    private lateinit var brand: BrandEvent
    private lateinit var brandUser: BrandUserTester
    private lateinit var product: Product

    @BeforeEach
    fun setUp() {
        val testScenario = testScenarioRunner.setup(testScenarioFactory)
        brand = testScenario.brand
        brandUser = testScenario.brandUser
        product = testScenario.product
    }

    @Test
    fun `sets brand product tags on a product owned by the brand`() {
        catalogsRPCServiceClient.SetProductTags().executeBlocking(
            SetProductTagsRequest(
                brandToken = brand.token.id,
                productToken = product.token,
                tagNames = listOf("summer", "bestseller"),
            ),
        )

        assertThat(associatedTagNames()).containsExactlyInAnyOrder("summer", "bestseller")
    }

    @Test
    fun `replaces existing brand product tags`() {
        catalogsRPCServiceClient.SetProductTags().executeBlocking(
            SetProductTagsRequest(
                brandToken = brand.token.id,
                productToken = product.token,
                tagNames = listOf("summer", "bestseller"),
            ),
        )

        catalogsRPCServiceClient.SetProductTags().executeBlocking(
            SetProductTagsRequest(
                brandToken = brand.token.id,
                productToken = product.token,
                tagNames = listOf("replaced"),
            ),
        )

        assertThat(associatedTagNames()).containsExactly("replaced")
    }

    @Test
    fun `clears brand product tags when tagNames is empty`() {
        catalogsRPCServiceClient.SetProductTags().executeBlocking(
            SetProductTagsRequest(
                brandToken = brand.token.id,
                productToken = product.token,
                tagNames = listOf("summer"),
            ),
        )

        catalogsRPCServiceClient.SetProductTags().executeBlocking(
            SetProductTagsRequest(
                brandToken = brand.token.id,
                productToken = product.token,
                tagNames = listOf(),
            ),
        )

        assertThat(associatedTagNames()).isEmpty()
    }

    @Test
    fun `returns not found when the product is not owned by the brand`() {
        val otherBrand = brandBuilderProvider.get().setName("Other Brand").build()

        assertThatThrownBy {
            catalogsRPCServiceClient.SetProductTags().executeBlocking(
                SetProductTagsRequest(
                    brandToken = otherBrand.token.id,
                    productToken = product.token,
                    tagNames = listOf("summer"),
                ),
            )
        }.isGrpcNotFound()
    }

    @Test
    fun `returns invalid argument when brandToken is missing`() {
        assertThatThrownBy {
            catalogsRPCServiceClient.SetProductTags().executeBlocking(
                SetProductTagsRequest(
                    productToken = product.token,
                    tagNames = listOf("summer"),
                ),
            )
        }.isGrpcInvalidArgument("brandToken")
    }

    @Test
    fun `returns not found when the product does not exist`() {
        assertThatThrownBy {
            catalogsRPCServiceClient.SetProductTags().executeBlocking(
                SetProductTagsRequest(
                    brandToken = brand.token.id,
                    productToken = Token.generate<PRODUCT>().id,
                    tagNames = listOf("summer"),
                ),
            )
        }.isGrpcNotFound()
    }

    private fun associatedTagNames(): List<String> {
        return brandUser.getAssociatedBrandProductTags(product.token!!.toToken<PRODUCT>())
            .brandProductTags
            .map { it.name!! }
    }
}
