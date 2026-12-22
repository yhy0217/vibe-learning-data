package com.faire.catalogs.products.actions

import com.faire.api.isGrpcInvalidArgument
import com.faire.api.isGrpcInvalidArgumentContaining
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.products.CatalogsRPCServiceClientTestModule
import com.faire.catalogs.products.getProduct
import com.faire.catalogs.proto.CatalogsRPCServiceClient
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.Image
import com.faire.proto.data.Product
import com.faire.proto.products.RemoveProductImageRequest
import com.faire.scenario.TestScenarioRunner
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.EXTERNAL_API_PRODUCTS)
internal class RemoveProductImageRPCActionTest {
    @MiskTestModule
    private val module = Modules.combine(
        TestCatalogsAppModule,
        CatalogsRPCServiceClientTestModule,
    )

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var externalApiTestScenarioFactory: ExternalApiTestScenario.Factory

    @Inject
    private lateinit var catalogsRPCServiceClient: CatalogsRPCServiceClient

    private lateinit var brand: BrandEvent
    private lateinit var brandUser: BrandUserTester
    private lateinit var product: Product
    private lateinit var image: Image

    @BeforeEach
    fun setup() {
        val scenario = testScenarioRunner.setup(externalApiTestScenarioFactory)
        brand = scenario.brand
        brandUser = scenario.brandUser
        product = scenario.product
        image = scenario.product.images.last()
    }

    @Test
    fun `throws badRequest when productToken is not provided`() {
        val request = RemoveProductImageRequest(
            imageToken = image.token!!,
        )

        assertThatThrownBy {
            catalogsRPCServiceClient.RemoveProductImage().executeBlocking(request)
        }.isGrpcInvalidArgument("productToken")
    }

    @Test
    fun `throws badRequest when imageToken is not provided`() {
        val request = RemoveProductImageRequest(
            productToken = product.token!!,
        )

        assertThatThrownBy {
            catalogsRPCServiceClient.RemoveProductImage().executeBlocking(request)
        }.isGrpcInvalidArgument("imageToken")
    }

    @Test
    fun `remove product images except for the final one`() {
        val originalImages = product.images

        catalogsRPCServiceClient.RemoveProductImage().executeBlocking(
            RemoveProductImageRequest(
                productToken = product.token!!,
                imageToken = originalImages[0].token,
            ),
        )
        assertThat(brandUser.getProduct(product.token!!).images.map { it.token })
            .containsExactlyElementsOf(originalImages.drop(1).map { it.token })

        catalogsRPCServiceClient.RemoveProductImage().executeBlocking(
            RemoveProductImageRequest(
                productToken = product.token!!,
                imageToken = originalImages[1].token,
            ),
        )
        assertThat(brandUser.getProduct(product.token!!).images.map { it.token })
            .containsExactlyElementsOf(originalImages.drop(2).map { it.token })

        assertThatThrownBy {
            catalogsRPCServiceClient.RemoveProductImage().executeBlocking(
                RemoveProductImageRequest(
                    productToken = product.token!!,
                    imageToken = originalImages[2].token,
                ),
            )
        }.isGrpcInvalidArgumentContaining("Cannot remove a published product's only image.")

        assertThat(brandUser.getProduct(product.token!!).images.map { it.token })
            .containsExactlyElementsOf(originalImages.drop(2).map { it.token })
    }
}
