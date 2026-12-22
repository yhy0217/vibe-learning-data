package com.faire.catalogs.actions.definitions.client

import com.faire.catalogs.proto.CatalogsRPCServiceMigratingApisClient
import com.faire.catalogs.proto.ClearProductTaxProfileRequest
import com.faire.catalogs.proto.ClearProductTaxProfileResponse
import com.faire.catalogs.proto.GetSelectedProductTokensRequest
import com.faire.catalogs.proto.GetSelectedProductTokensResponse
import com.faire.catalogs.proto.UpdateProductTaxProfileRequest
import com.faire.catalogs.proto.UpdateProductTaxProfileResponse
import com.faire.core.http.safeExecute
import com.faire.proto.data.UpdateBrandProductRequest
import com.faire.proto.data.UpdateBrandProductResponse
import com.faire.proto.product.GetBrandProductsRequest
import com.faire.proto.product.GetBrandProductsResponse
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Duration

// All timeouts are derived by looking at the `@Deadline` annotation for the called action.
private val UPDATE_PRODUCT_TIMEOUT = Duration.ofMinutes(2)

@Singleton
internal class RPCCatalogsServiceMigratingBulkProductEditorApisClientAdapter @Inject internal constructor(
    private val catalogsRPCServiceMigratingApisClient: CatalogsRPCServiceMigratingApisClient,
) : CatalogsServiceMigratingBulkProductEditorApisClient {

    override fun updateBrandProductUpdate(request: UpdateBrandProductRequest): UpdateBrandProductResponse {
        return catalogsRPCServiceMigratingApisClient.UpdateBrandProduct()
            .safeExecute(request, timeout = UPDATE_PRODUCT_TIMEOUT) { _, e -> throw e }
    }

    override fun getBrandProducts(request: GetBrandProductsRequest): GetBrandProductsResponse {
        return catalogsRPCServiceMigratingApisClient.GetBrandProducts().safeExecute(
            request = request,
        ) { _, e -> throw e }
    }

    override fun getSelectedProductTokens(
        request: GetSelectedProductTokensRequest,
    ): GetSelectedProductTokensResponse {
        return catalogsRPCServiceMigratingApisClient.GetSelectedProductTokens().safeExecute(
            request = request,
        ) { _, e -> throw e }
    }

    override fun updateProductTaxProfile(
        request: UpdateProductTaxProfileRequest,
    ): UpdateProductTaxProfileResponse {
        return catalogsRPCServiceMigratingApisClient.UpdateProductTaxProfile().safeExecute(
            request = request,
        ) { _, e -> throw e }
    }

    override fun clearProductTaxProfile(
        request: ClearProductTaxProfileRequest,
    ): ClearProductTaxProfileResponse {
        return catalogsRPCServiceMigratingApisClient.ClearProductTaxProfile().safeExecute(
            request = request,
        ) { _, e -> throw e }
    }
}
