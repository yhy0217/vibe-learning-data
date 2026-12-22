package com.faire.catalogs.products.actions

import com.faire.api.isGrpcInvalidArgument
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.products.CatalogsRPCServiceClientTestModule
import com.faire.catalogs.proto.CatalogsRPCServiceClient
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.products.DeleteProductRequest
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class DeleteProductRPCActionTest {

    @MiskTestModule
    private val module = Modules.combine(
        TestCatalogsAppModule,
        CatalogsRPCServiceClientTestModule,
    )

    @Inject
    private lateinit var catalogsRPCServiceClient: CatalogsRPCServiceClient

    @Test
    fun `DeleteProduct throws badRequest when productToken is not provided`() {
        val request = DeleteProductRequest()

        assertThatThrownBy {
            catalogsRPCServiceClient.DeleteProduct().executeBlocking(request)
        }.isGrpcInvalidArgument("productToken")
    }
}
