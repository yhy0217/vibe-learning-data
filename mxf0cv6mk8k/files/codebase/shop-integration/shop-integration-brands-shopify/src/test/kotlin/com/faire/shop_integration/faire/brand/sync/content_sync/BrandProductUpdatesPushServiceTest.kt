package com.faire.shop_integration.faire.brand.sync.content_sync

import com.faire.catalogs.client.CatalogsServiceClient
import com.faire.catalogs.proto.UpdateProductRequest
import com.faire.catalogs.proto.UpdateProductResponse
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.fieldmask.FieldMaskBuilder
import com.faire.product.ProductCreationSource
import com.faire.proto.data.Product
import com.faire.proto.product.BrandProductUpdate
import com.faire.shop_integration.client.ApiFailure
import com.faire.shop_integration.client.ApiFailureException
import com.faire.shop_integration.client.ApiFailureReason
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_SHOPIFY_CONTENT_SYNC)
internal class BrandProductUpdatesPushServiceTest {
    private val catalogsServiceClient = mockk<CatalogsServiceClient>()
    private val service = BrandProductUpdatesPushService(catalogsServiceClient)

    @Test
    fun `updateProduct sets source when not provided`() {
        val productToken: Token<PRODUCT> = "p_test123".toToken()
        val updateRequest = UpdateProductRequest(
            product = BrandProductUpdate(
                token = productToken.id,
                brandToken = "b_test456",
                name = "Test Product",
                updateMask = FieldMaskBuilder<BrandProductUpdate>().add(BrandProductUpdate::name).build(),
            ),
            // source is not set
        )

        every {
            catalogsServiceClient.updateProduct(
                match { request ->
                    // Verify that source was set
                    request.source != null &&
                        request.source?.createdWith == Product.CreatedWith.BRAND_PORTAL_IMPORT_FROM_SHOPIFY &&
                        request.source?.createdBy == Product.CreatedBy.BRAND
                },
            )
        } returns UpdateProductResponse(
            product = Product(
                token = productToken.id,
                name = "Test Product",
            ),
        )

        val result = service.updateProduct(
            faireProductToken = productToken,
            updateProductRequest = updateRequest,
            productSyncType = "content",
        )

        assertThat(result).isInstanceOf(BrandProductUpdatesPushService.UpdateProductResult.Success::class.java)
    }

    @Test
    fun `updateProduct preserves source when already provided`() {
        val productToken: Token<PRODUCT> = "p_test123".toToken()
        val customSource = ProductCreationSource(
            createdBy = Product.CreatedBy.FAIRE,
            createdByUserToken = "u_admin123".toToken(),
            createdWith = Product.CreatedWith.ADMIN_BULK_IMPORT_CSV,
        ).toProto()

        val updateRequest = UpdateProductRequest(
            product = BrandProductUpdate(
                token = productToken.id,
                brandToken = "b_test456",
                name = "Test Product",
                updateMask = FieldMaskBuilder<BrandProductUpdate>().add(BrandProductUpdate::name).build(),
            ),
            source = customSource,
        )

        every {
            catalogsServiceClient.updateProduct(
                match { request ->
                    // Verify that the custom source was preserved
                    request.source == customSource &&
                        request.source?.createdWith == Product.CreatedWith.ADMIN_BULK_IMPORT_CSV &&
                        request.source?.createdBy == Product.CreatedBy.FAIRE
                },
            )
        } returns UpdateProductResponse(
            product = Product(
                token = productToken.id,
                name = "Test Product",
            ),
        )

        val result = service.updateProduct(
            faireProductToken = productToken,
            updateProductRequest = updateRequest,
            productSyncType = "content",
        )

        assertThat(result).isInstanceOf(BrandProductUpdatesPushService.UpdateProductResult.Success::class.java)
    }

    @Test
    fun `transient errors return TransientFailure and is retried`() {
        val productToken: Token<PRODUCT> = Token.generate()
        val updateRequest = UpdateProductRequest(
            product = BrandProductUpdate(
                token = productToken.id,
                brandToken = "b_test456",
                lifecycleState = Product.LifecycleState.PUBLISHED,
                updateMask = FieldMaskBuilder<BrandProductUpdate>()
                    .add(BrandProductUpdate::lifecycleState)
                    .build(),
            ),
        )

        val transientError = ApiFailure(
            reason = ApiFailureReason.INTERNAL_SERVER_ERROR, // Transient error
            httpCode = 500,
            httpBody = "Internal server error",
        )

        every { catalogsServiceClient.updateProduct(any()) } throws ApiFailureException(transientError)

        val result = service.updateProduct(
            faireProductToken = productToken,
            updateProductRequest = updateRequest,
            productSyncType = "status",
            suppressApiBadRequests = true,
        )

        // Transient errors should be retried, not suppressed
        assertThat(result).isInstanceOf(BrandProductUpdatesPushService.UpdateProductResult.TransientFailure::class.java)
        assertThat((result as BrandProductUpdatesPushService.UpdateProductResult.TransientFailure).exception.shouldRetry)
            .isTrue()
    }
}
