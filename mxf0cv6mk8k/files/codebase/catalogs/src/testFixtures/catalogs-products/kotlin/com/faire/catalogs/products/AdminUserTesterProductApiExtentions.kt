package com.faire.catalogs.products

import com.faire.catalogs.products.endpoint.AdminDeleteAllBrandProductsAction
import com.faire.catalogs.products.endpoint.BulkDeleteProductsAction
import com.faire.catalogs.products.endpoint.BulkUpdateProductLifecycleStateAction
import com.faire.catalogs.products.endpoint.CreateBrandProductAction
import com.faire.catalogs.products.endpoint.UpdateBrandProductAction
import com.faire.catalogs.products.endpoint.UpdateNonReturnabilityAction
import com.faire.catalogs.test.users.AdminUserTester
import com.faire.common.toToken
import com.faire.core.protos.toBrandProductUpdate
import com.faire.products.taxonomy.createTaxonomyType
import com.faire.proto.data.BulkDeleteProductsRequest
import com.faire.proto.data.BulkDeleteProductsResponse
import com.faire.proto.data.BulkUpdateProductLifecycleStateRequest
import com.faire.proto.data.BulkUpdateProductLifecycleStateResponse
import com.faire.proto.data.CreateBrandProductRequest
import com.faire.proto.data.CreateBrandProductResponse
import com.faire.proto.data.CreateTaxonomyTypeResponse
import com.faire.proto.data.IgnoreProductNonReturnabilityRequest
import com.faire.proto.data.Product
import com.faire.proto.data.TaxConfiguration
import com.faire.proto.data.TaxonomyType
import com.faire.proto.data.UpdateBrandProductRequest
import com.faire.proto.data.UpdateBrandProductResponse
import com.faire.proto.product.BrandProductUpdate

internal fun AdminUserTester.bulkUpdateProductLifecycleState(
    brandToken: String,
    productTokens: List<String>,
    state: Product.LifecycleState?,
): BulkUpdateProductLifecycleStateResponse {
    return action<BulkUpdateProductLifecycleStateAction>().bulkUpdateProductLifecycleState(
        brandToken = brandToken,
        request = BulkUpdateProductLifecycleStateRequest(
            productTokens = productTokens,
            state = state,
        ),
    )
}

internal fun AdminUserTester.bulkDeleteProducts(
    brandToken: String,
    productTokens: List<String>,
): BulkDeleteProductsResponse {
    return action<BulkDeleteProductsAction>().bulkDeleteProducts(
        brandToken = brandToken.toToken(),
        request = BulkDeleteProductsRequest(
            productTokens = productTokens,
        ),
    )
}

internal fun AdminUserTester.deleteAllProductsForBrand(brandToken: String) {
    action<AdminDeleteAllBrandProductsAction>().deleteAllProducts(brandToken)
}

fun AdminUserTester.createTaxonomyType(
    type: String,
    typeGroupName: String = type,
): CreateTaxonomyTypeResponse {
    val taxonomyType = serviceEventFixture.createTaxonomyType(
        name = type,
        groupName = typeGroupName,
    )
    return CreateTaxonomyTypeResponse(
        type = TaxonomyType(
            token = taxonomyType.token.id,
            name = taxonomyType.name,
            groupName = taxonomyType.groupName,
        ),
    )
}

internal fun AdminUserTester.ignoreProductNonReturnability(
    productToken: String,
    ignoredNonReturnableReason: Product.NonReturnableReason,
): Product {
    return action<UpdateNonReturnabilityAction>().updateNonReturnability(
        productToken,
        IgnoreProductNonReturnabilityRequest(ignoredNonReturnableReason),
    ).product!!
}

fun AdminUserTester.createProduct(
    product: Product,
    taxConfiguration: TaxConfiguration? = null,
): CreateBrandProductResponse = createProduct(product.toBrandProductUpdate(), taxConfiguration)

fun AdminUserTester.createProduct(
    product: BrandProductUpdate,
    taxConfiguration: TaxConfiguration? = null,
): CreateBrandProductResponse {
    return action<CreateBrandProductAction>().createBrandProduct(
        CreateBrandProductRequest(
            product = product,
            taxConfiguration = taxConfiguration,
        ),
    )
}

fun AdminUserTester.updateProduct(
    product: BrandProductUpdate,
    taxConfiguration: TaxConfiguration? = null,
    updateTaxConfiguration: Boolean = false,
): UpdateBrandProductResponse {
    return action<UpdateBrandProductAction>().updateBrandProductUpdate(
        UpdateBrandProductRequest(
            product = product,
            updateTaxConfiguration = updateTaxConfiguration,
            taxConfiguration = taxConfiguration,
        ),
    )
}

fun AdminUserTester.updateProduct(
    product: Product,
    taxConfiguration: TaxConfiguration? = null,
): UpdateBrandProductResponse {
    return updateProduct(
        product = product.toBrandProductUpdate(),
        taxConfiguration = taxConfiguration,
        updateTaxConfiguration = false,
    )
}
