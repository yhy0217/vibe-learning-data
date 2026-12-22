package com.faire.catalogs.products

import com.faire.catalogs.brand_product_tags.endpoint.CreateBrandProductTagAction
import com.faire.catalogs.brand_product_tags.endpoint.DeleteBrandProductTagAssociationAction
import com.faire.catalogs.brand_product_tags.endpoint.GetAllBrandProductTagsAction
import com.faire.catalogs.brand_product_tags.endpoint.GetAssociatedBrandProductTagsAction
import com.faire.catalogs.brand_product_tags.endpoint.GetBrandProductTagsForProductsAction
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.common.Token
import com.faire.common.TokenType.BRAND_PRODUCT_TAG
import com.faire.common.TokenType.PRODUCT
import com.faire.proto.data.CreateBrandProductTagRequest
import com.faire.proto.data.CreateBrandProductTagResponse
import com.faire.proto.data.DeleteBrandProductTagAssociationResponse
import com.faire.proto.data.GetAllBrandProductTagsResponse
import com.faire.proto.data.GetAssociatedBrandProductTagsResponse
import com.faire.proto.data.GetBrandProductTagsForProductsRequest
import com.faire.proto.data.GetBrandProductTagsForProductsResponse

fun BrandUserTester.getAllBrandProductTags(
    query: String? = null,
    page: Int? = null,
    pageSize: Int? = null,
    excludeProduct: Token<PRODUCT>? = null,
): GetAllBrandProductTagsResponse {
    return action<GetAllBrandProductTagsAction>().getAllBrandProductTags(
        brandToken = this.getBrandToken(),
        query = query,
        page = page,
        pageSize = pageSize,
        excludeProduct = excludeProduct,
    )
}

fun BrandUserTester.getAssociatedBrandProductTags(
    productToken: Token<PRODUCT>,
): GetAssociatedBrandProductTagsResponse {
    return action<GetAssociatedBrandProductTagsAction>().getAssociatedBrandProductTags(
        brandToken = this.getBrandToken(),
        productToken = productToken,
    )
}

fun BrandUserTester.createBrandProductTag(
    productToken: Token<PRODUCT>,
    createBrandProductTagRequest: CreateBrandProductTagRequest,
): CreateBrandProductTagResponse {
    return action<CreateBrandProductTagAction>().createBrandProductTag(
        productToken = productToken,
        brandToken = this.getBrandToken(),
        createBrandProductTagRequest = createBrandProductTagRequest,
    )
}

fun BrandUserTester.deleteBrandProductTagAssociation(
    productToken: Token<PRODUCT>,
    brandProductTagToken: Token<BRAND_PRODUCT_TAG>,
): DeleteBrandProductTagAssociationResponse {
    return action<DeleteBrandProductTagAssociationAction>().deleteBrandProductTagAssociation(
        brandToken = this.getBrandToken(),
        productToken = productToken,
        brandProductTagToken = brandProductTagToken,
    )
}

fun BrandUserTester.getBrandProductTagsForProducts(
    productTokens: List<Token<PRODUCT>>,
): GetBrandProductTagsForProductsResponse {
    return action<GetBrandProductTagsForProductsAction>().getBrandProductTagsForProducts(
        brandToken = this.getBrandToken(),
        getBrandProductTagsForProductsRequest = GetBrandProductTagsForProductsRequest(
            productTokens = productTokens.map { it.id },
        ),
    )
}
