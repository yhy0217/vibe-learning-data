package com.faire.catalogs.products.actions

import com.faire.api.isGrpcInvalidArgument
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.products.CatalogsRPCServiceClientTestModule
import com.faire.catalogs.proto.CatalogsRPCServiceClient
import com.faire.catalogs.proto.CreateProductRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.product.BrandProductUpdate
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class CreateProductRPCActionTest {

    @MiskTestModule
    private val module = Modules.combine(
        TestCatalogsAppModule,
        CatalogsRPCServiceClientTestModule,
    )

    @Inject
    private lateinit var catalogsRPCServiceClient: CatalogsRPCServiceClient

    @Test
    fun `CreateProduct throws badRequest when product is not provided`() {
        val request = CreateProductRequest()

        assertThatThrownBy {
            catalogsRPCServiceClient.CreateProduct().executeBlocking(request)
        }.isGrpcInvalidArgument("product")
    }

    @Test
    fun `CreateProduct throws badRequest when source is not provided`() {
        val request = CreateProductRequest(
            product = BrandProductUpdate(),
        )

        assertThatThrownBy {
            catalogsRPCServiceClient.CreateProduct().executeBlocking(request)
        }.isGrpcInvalidArgument("source")
    }
}
