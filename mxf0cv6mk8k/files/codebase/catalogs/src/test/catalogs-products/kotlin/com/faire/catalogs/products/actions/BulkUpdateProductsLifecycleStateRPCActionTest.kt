package com.faire.catalogs.products.actions

import com.faire.catalogs.products.endpoint.BulkUpdateProductsLifecycleStateRPCAction
import com.faire.catalogs.products.service.ProductLifecycleStateService
import com.faire.catalogs.proto.BulkUpdateProductLifecycleStateRequest
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.product.ProductCreationSource
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val ERROR_MESSAGE = "error"

/**
 * Unit tests for [BulkUpdateProductsLifecycleStateRPCAction]. Verifies it extracts the request's changeSource
 * and forwards it to [ProductLifecycleStateService]; it does not derive or assume a source itself, since this
 * s2s endpoint has no session to derive one from and is called by more than one caller (e.g. the brand-portal
 * bulk editor and Trust & Safety's internal product review resolution).
 */
@TagProductArea(ProductArea.PRODUCTS_API)
internal class BulkUpdateProductsLifecycleStateRPCActionTest {
    private val productToken = Token.generate<PRODUCT>()

    private val productLifecycleStateService: ProductLifecycleStateService = mockk()
    private val action = BulkUpdateProductsLifecycleStateRPCAction(productLifecycleStateService)

    @Test
    fun `forwards the request's change source to the service`() {
        val forwardedSources = mutableListOf<ProductCreationSource?>()
        every { productLifecycleStateService.bulkUpdateProductsStatesByToken(any(), any()) } answers {
            forwardedSources += secondArg<ProductCreationSource?>()
            mapOf()
        }

        action.BulkUpdateProductsLifecycleState(
            BulkUpdateProductLifecycleStateRequest(
                updates = listOf(
                    BulkUpdateProductLifecycleStateRequest.ProductLifecycleStateUpdate(
                        productToken = productToken.id,
                        lifecycleState = PUBLISHED,
                    ),
                ),
                changeSource = ProductCreationSource.SHOP_INTEGRATION_SOURCE.toProto(),
            ),
        )

        assertThat(forwardedSources).containsExactly(ProductCreationSource.SHOP_INTEGRATION_SOURCE)
    }

    @Test
    fun `forwards a null change source when the request has none`() {
        val forwardedSources = mutableListOf<ProductCreationSource?>()
        every { productLifecycleStateService.bulkUpdateProductsStatesByToken(any(), any()) } answers {
            forwardedSources += secondArg<ProductCreationSource?>()
            mapOf()
        }

        action.BulkUpdateProductsLifecycleState(
            BulkUpdateProductLifecycleStateRequest(
                updates = listOf(
                    BulkUpdateProductLifecycleStateRequest.ProductLifecycleStateUpdate(
                        productToken = productToken.id,
                        lifecycleState = PUBLISHED,
                    ),
                ),
            ),
        )

        assertThat(forwardedSources).containsExactly(null)
    }

    @Test
    fun `returns the per-product errors from the service`() {
        val failedProductToken = Token.generate<PRODUCT>()
        every { productLifecycleStateService.bulkUpdateProductsStatesByToken(any(), any()) } returns mapOf(
            failedProductToken to ERROR_MESSAGE,
        )

        val response = action.BulkUpdateProductsLifecycleState(
            BulkUpdateProductLifecycleStateRequest(
                updates = listOf(productToken, failedProductToken).map { token ->
                    BulkUpdateProductLifecycleStateRequest.ProductLifecycleStateUpdate(
                        productToken = token.id,
                        lifecycleState = PUBLISHED,
                    )
                },
            ),
        )

        assertThat(response.errorsByProductToken)
            .containsExactlyEntriesOf(mapOf(failedProductToken.id to ERROR_MESSAGE))
    }

    @Test
    fun `returns no errors when every update succeeds`() {
        every { productLifecycleStateService.bulkUpdateProductsStatesByToken(any(), any()) } returns mapOf()

        val response = action.BulkUpdateProductsLifecycleState(
            BulkUpdateProductLifecycleStateRequest(
                updates = listOf(
                    BulkUpdateProductLifecycleStateRequest.ProductLifecycleStateUpdate(
                        productToken = productToken.id,
                        lifecycleState = PUBLISHED,
                    ),
                ),
            ),
        )

        assertThat(response.errorsByProductToken).isEmpty()
    }
}
