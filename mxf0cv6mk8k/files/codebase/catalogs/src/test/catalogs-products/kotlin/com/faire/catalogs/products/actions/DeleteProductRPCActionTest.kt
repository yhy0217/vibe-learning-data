package com.faire.catalogs.products.actions

import com.faire.catalogs.products.endpoint.DeleteProductRPCAction
import com.faire.catalogs.products.service.ProductLifecycleStateService
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.product.ProductCreationSource
import com.faire.proto.products.DeleteProductRequest
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

/**
 * Unit tests for [DeleteProductRPCAction]. Verifies it extracts the productToken and changeSource from the
 * request and forwards them as-is to [ProductLifecycleStateService]; it does not derive or assume a source
 * itself, since this s2s endpoint has no session to derive one from.
 */
@TagProductArea(ProductArea.PRODUCTS_API)
internal class DeleteProductRPCActionTest {
    private val productToken = Token.generate<PRODUCT>()

    private val productLifecycleStateService: ProductLifecycleStateService = mockk()
    private val action = DeleteProductRPCAction(productLifecycleStateService)

    @Test
    fun `forwards the request's change source to the service`() {
        val forwardedSources = mutableListOf<ProductCreationSource?>()
        every { productLifecycleStateService.deleteProduct(productToken, any()) } answers {
            forwardedSources += secondArg<ProductCreationSource?>()
        }

        action.DeleteProduct(
            DeleteProductRequest(
                productToken = productToken.id,
                changeSource = ProductCreationSource.SHOP_INTEGRATION_SOURCE.toProto(),
            ),
        )

        assertThat(forwardedSources).containsExactly(ProductCreationSource.SHOP_INTEGRATION_SOURCE)
    }

    @Test
    fun `forwards a null change source when the request has none`() {
        val forwardedSources = mutableListOf<ProductCreationSource?>()
        every { productLifecycleStateService.deleteProduct(productToken, any()) } answers {
            forwardedSources += secondArg<ProductCreationSource?>()
        }

        action.DeleteProduct(DeleteProductRequest(productToken = productToken.id))

        assertThat(forwardedSources).containsExactly(null)
    }
}
