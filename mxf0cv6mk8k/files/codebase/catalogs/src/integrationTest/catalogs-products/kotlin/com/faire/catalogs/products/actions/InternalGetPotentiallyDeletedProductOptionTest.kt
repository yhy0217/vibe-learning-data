package com.faire.catalogs.products.actions

import com.faire.api.isGrpcInvalidArgument
import com.faire.api.isGrpcNotFound
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.products.CatalogsRPCServiceClientTestModule
import com.faire.catalogs.proto.CatalogsRPCServiceClient
import com.faire.catalogs.proto.InternalGetPotentiallyDeletedProductOptionRequest
import com.faire.catalogs.proto.UpdateProductRequest
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test.test_scenario.BrandWithProductTestScenario
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.fieldmask.FieldMaskBuilder
import com.faire.core.protos.toBrandProductOptionUpdate
import com.faire.product.ProductBuilder
import com.faire.product.ProductCreationSource
import com.faire.product.adminBulkUpload
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState
import com.faire.proto.product.BrandProductOptionUpdate
import com.faire.proto.product.BrandProductUpdate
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

@TagProductArea(ProductArea.EXTERNAL_API_PRODUCTS)
@MiskTest(startService = true)
internal class InternalGetPotentiallyDeletedProductOptionTest {
    @MiskTestModule
    private val module = Modules.combine(
        TestCatalogsAppModule,
        CatalogsRPCServiceClientTestModule,
    )

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var testScenarioFactory: BrandWithProductTestScenario.Factory

    @Inject
    private lateinit var catalogsRPCServiceClient: CatalogsRPCServiceClient

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    private lateinit var brand: BrandEvent
    private lateinit var brandUser: BrandUserTester
    private lateinit var product: Product

    @BeforeEach
    fun setup() {
        val testScenario = testScenarioRunner.setup(testScenarioFactory)
        brand = testScenario.brand
        brandUser = testScenario.brandUser
        product = testScenario.product
    }

    @Test
    fun `successfully fetches both deleted and non-deleted options`() {
        val productOptionToken = product.options.single().token
        val request = InternalGetPotentiallyDeletedProductOptionRequest(
            brandToken = brand.token.id,
            productToken = product.token,
            productOptionToken = productOptionToken,
        )

        val nonDeletedResponse =
            catalogsRPCServiceClient.InternalGetPotentiallyDeletedProductOption().executeBlocking(request)
        assertThat(nonDeletedResponse.productOption).isNotNull()
        assertThat(nonDeletedResponse.productOption!!.lifecycleState).isEqualTo(LifecycleState.PUBLISHED)

        // delete the option and create a new option (new option required so that the product is still valid)
        val updateProductRequest = UpdateProductRequest(
            product = BrandProductUpdate(
                brandToken = brand.token.id,
                token = product.token,
                updateMask = FieldMaskBuilder<BrandProductUpdate>().add(BrandProductUpdate::options).build(),
                options = listOf(
                    // delete the original option
                    BrandProductOptionUpdate(
                        token = productOptionToken,
                        lifecycleState = LifecycleState.SOFT_DELETED,
                        updateMask = FieldMaskBuilder<BrandProductOptionUpdate>()
                            .add(BrandProductOptionUpdate::lifecycleState)
                            .build(),
                    ),
                    // create a new option similar enough to pass validation
                    product.options.single().toBrandProductOptionUpdate().copy(
                        token = null,
                    ),
                ),
            ),
            source = ProductCreationSource.adminBulkUpload.toProto(),
        )
        catalogsRPCServiceClient.UpdateProduct().executeBlocking(updateProductRequest)

        val deletedOptionResponse =
            catalogsRPCServiceClient.InternalGetPotentiallyDeletedProductOption().executeBlocking(request)
        assertThat(deletedOptionResponse.productOption).isNotNull()
        assertThat(deletedOptionResponse.productOption!!.lifecycleState).isEqualTo(LifecycleState.SOFT_DELETED)
    }

    @Test
    fun `product token is optional`() {
        val productOptionToken = product.options.single().token
        val request = InternalGetPotentiallyDeletedProductOptionRequest(
            brandToken = brand.token.id,
            productOptionToken = productOptionToken,
        )

        val nonDeletedResponse =
            catalogsRPCServiceClient.InternalGetPotentiallyDeletedProductOption().executeBlocking(request)
        assertThat(nonDeletedResponse.productOption).isNotNull()
        assertThat(nonDeletedResponse.productOption!!.lifecycleState).isEqualTo(LifecycleState.PUBLISHED)
    }

    @Test
    fun `validate required fields and permissions`() {
        val productOptionToken = product.options.single().token
        val anotherProduct = productBuilderProvider.get().build(brand)

        var request = InternalGetPotentiallyDeletedProductOptionRequest(
            productToken = product.token,
            productOptionToken = productOptionToken,
        )

        // missing brandToken
        assertThatThrownBy {
            catalogsRPCServiceClient.InternalGetPotentiallyDeletedProductOption().executeBlocking(request)
        }.isGrpcInvalidArgument()

        request = request.copy(
            productToken = product.token,
            productOptionToken = null,
        )
        // missing optionToken
        assertThatThrownBy {
            catalogsRPCServiceClient.InternalGetPotentiallyDeletedProductOption().executeBlocking(request)
        }.isGrpcInvalidArgument()

        request = request.copy(
            productOptionToken = productOptionToken,
            brandToken = Token.generate<BRAND>().id,
        )
        // product does not belong to brand
        assertThatThrownBy {
            catalogsRPCServiceClient.InternalGetPotentiallyDeletedProductOption().executeBlocking(request)
        }.isGrpcNotFound()

        request = request.copy(
            brandToken = brand.token.id,
            productToken = anotherProduct.token,
            productOptionToken = productOptionToken,
        )
        // option does not belong to product
        assertThatThrownBy {
            catalogsRPCServiceClient.InternalGetPotentiallyDeletedProductOption().executeBlocking(request)
        }.isGrpcNotFound()

        request = request.copy(
            productToken = product.token,
            productOptionToken = Token.generate<PRODUCT_OPTION>().id,
        )
        // option does not exist at all
        assertThatThrownBy {
            catalogsRPCServiceClient.InternalGetPotentiallyDeletedProductOption().executeBlocking(request)
        }.isGrpcNotFound()
    }
}
