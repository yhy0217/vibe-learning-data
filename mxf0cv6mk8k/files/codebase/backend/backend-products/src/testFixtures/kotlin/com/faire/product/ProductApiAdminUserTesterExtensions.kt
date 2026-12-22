package com.faire.product

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.product.api.AdminProductApi
import com.faire.product.api.ProductApi
import com.faire.proto.admin.AdminProductInfoResponse
import com.faire.proto.data.BulkUpdateProductLifecycleStateRequest
import com.faire.proto.data.BulkUpdateProductLifecycleStateResponse
import com.faire.proto.data.Product
import com.faire.proto.data.ProductTaxonomyAttributesAndValuesResponse
import com.faire.users.AdminUserTester
import com.faire.users.BrandUserTester
import com.faire.users.maker_editor.MakerEditorUserTester

fun AdminUserTester.getProduct(
    productToken: Token<PRODUCT>,
): AdminProductInfoResponse {
    return api<AdminProductApi>().getProduct(productToken)
}

fun BrandUserTester.bulkUpdateProductLifecycleState(
    state: Product.LifecycleState,
    vararg productTokens: String,
): BulkUpdateProductLifecycleStateResponse {
    return api<ProductApi>().bulkUpdateProductLifecycleState(
        brandToken.toToken(),
        BulkUpdateProductLifecycleStateRequest(
            productTokens = productTokens.toList(),
            state = state,
        ),
    )
}

fun BrandUserTester.bulkUpdateProductLifecycleState(
    brandToken: String,
    productTokens: List<String>,
    state: Product.LifecycleState,
): BulkUpdateProductLifecycleStateResponse {
    return api<ProductApi>().bulkUpdateProductLifecycleState(
        brandToken.toToken(),
        BulkUpdateProductLifecycleStateRequest(
            productTokens = productTokens,
            state = state,
        ),
    )
}

fun MakerEditorUserTester.bulkUpdateProductLifecycleState(
    brandToken: String,
    productTokens: List<String>,
    state: Product.LifecycleState,
): BulkUpdateProductLifecycleStateResponse {
    return api<ProductApi>().bulkUpdateProductLifecycleState(
        brandToken.toToken(),
        BulkUpdateProductLifecycleStateRequest(
            productTokens = productTokens,
            state = state,
        ),
    )
}

fun AdminUserTester.bulkUpdateProductLifecycleState(
    brandToken: String,
    productTokens: List<String>,
    state: Product.LifecycleState?,
): BulkUpdateProductLifecycleStateResponse {
    return api<ProductApi>().bulkUpdateProductLifecycleState(
        brandToken.toToken(),
        BulkUpdateProductLifecycleStateRequest(
            productTokens = productTokens,
            state = state,
        ),
    )
}

fun AdminUserTester.getProductTaxonomyAttributesAndValues(
    productToken: Token<PRODUCT>,
): ProductTaxonomyAttributesAndValuesResponse {
    return api<ProductApi>().getProductTaxonomyAttributesAndValues(productToken)
}
