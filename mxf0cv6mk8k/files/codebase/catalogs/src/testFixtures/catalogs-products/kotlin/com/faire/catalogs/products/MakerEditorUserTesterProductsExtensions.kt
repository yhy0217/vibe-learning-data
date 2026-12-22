package com.faire.catalogs.products

import com.faire.catalogs.prepack.endpoint.CreateOrUpdatePrepackBatchAction
import com.faire.catalogs.products.endpoint.BatchUpdateProductAction
import com.faire.catalogs.products.endpoint.UpdateBrandProductAction
import com.faire.catalogs.test.users.MakerEditorUserTester
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.proto.data.BatchUpdateProductCollectionsRequest
import com.faire.proto.data.BatchUpdateProductCollectionsResponse
import com.faire.proto.data.TaxConfiguration
import com.faire.proto.data.UpdateBrandProductRequest
import com.faire.proto.data.UpdateBrandProductResponse
import com.faire.proto.product.BrandProductUpdate
import com.faire.proto.product.SubmitProductBatchUpdateRequest
import com.faire.proto.product.SubmitProductBatchUpdateResponse

fun MakerEditorUserTester.updateProduct(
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

fun MakerEditorUserTester.submitBatchProductUpdate(
    brandToken: Token<BRAND>,
    request: SubmitProductBatchUpdateRequest,
): SubmitProductBatchUpdateResponse {
    return action<BatchUpdateProductAction>().submitBatchProductUpdate(brandToken, request)
}

fun MakerEditorUserTester.createOrUpdatePrepackBatch(
    request: BatchUpdateProductCollectionsRequest,
): BatchUpdateProductCollectionsResponse {
    return action<CreateOrUpdatePrepackBatchAction>().createOrUpdatePrepackBatch(request)
}
