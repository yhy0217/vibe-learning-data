package com.faire.catalogs

import com.faire.catalogs.actions.definitions.client.CatalogsServiceMigratingBulkProductEditorApisClient
import com.faire.catalogs.products.endpoint.GetBrandProductsApiHelper
import com.faire.catalogs.products.endpoint.ProductUpdateApiHelper
import com.faire.catalogs.products.endpoint.SelectedProductTokensResolver
import com.faire.catalogs.products.service.ProductTaxProfileManager
import com.faire.catalogs.proto.ClearProductTaxProfileRequest
import com.faire.catalogs.proto.ClearProductTaxProfileResponse
import com.faire.catalogs.proto.GetSelectedProductTokensRequest
import com.faire.catalogs.proto.GetSelectedProductTokensResponse
import com.faire.catalogs.proto.UpdateProductTaxProfileRequest
import com.faire.catalogs.proto.UpdateProductTaxProfileResponse
import com.faire.common.toToken
import com.faire.persistence.Transactor
import com.faire.proto.data.UpdateBrandProductRequest
import com.faire.proto.data.UpdateBrandProductResponse
import com.faire.proto.product.GetBrandProductsRequest
import com.faire.proto.product.GetBrandProductsResponse
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class LocalCatalogsServiceMigratingBulkProductEditorApisClient @Inject constructor(
    private val transactor: Transactor,
    private val productUpdateApiHelper: ProductUpdateApiHelper,
    private val productTaxProfileManager: ProductTaxProfileManager,
    private val getBrandProductsApiHelper: GetBrandProductsApiHelper,
    private val selectedProductTokensResolver: SelectedProductTokensResolver,
) : CatalogsServiceMigratingBulkProductEditorApisClient {
    override fun getBrandProducts(request: GetBrandProductsRequest): GetBrandProductsResponse {
        check(!transactor.inTransaction())

        return getBrandProductsApiHelper.getBrandProducts(request)
    }

    override fun getSelectedProductTokens(
        request: GetSelectedProductTokensRequest,
    ): GetSelectedProductTokensResponse {
        check(!transactor.inTransaction())

        return selectedProductTokensResolver.getSelectedProductTokens(request)
    }

    override fun updateBrandProductUpdate(request: UpdateBrandProductRequest): UpdateBrandProductResponse {
        check(!transactor.inTransaction())

        return productUpdateApiHelper.updateBrandProductUpdate(request)
    }

    override fun updateProductTaxProfile(
        request: UpdateProductTaxProfileRequest,
    ): UpdateProductTaxProfileResponse {
        check(!transactor.inTransaction())

        val productToken = requireNotNull(request.productToken) { "Product token is required" }
        val taxConfiguration = requireNotNull(request.taxConfiguration) { "Tax configuration is required" }
        productTaxProfileManager.setProductTaxProfile(
            productToken = productToken.toToken(),
            taxConfiguration = taxConfiguration,
        )

        return UpdateProductTaxProfileResponse()
    }

    override fun clearProductTaxProfile(
        request: ClearProductTaxProfileRequest,
    ): ClearProductTaxProfileResponse {
        check(!transactor.inTransaction())

        val productToken = requireNotNull(request.productToken) { "Product token is required" }
        productTaxProfileManager.clearProductTaxProfile(productToken.toToken())

        return ClearProductTaxProfileResponse()
    }
}
