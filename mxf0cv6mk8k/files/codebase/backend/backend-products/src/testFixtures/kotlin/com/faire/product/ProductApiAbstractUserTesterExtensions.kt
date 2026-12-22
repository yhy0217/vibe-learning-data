package com.faire.product

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_BASED_COLLECTION
import com.faire.common.toToken
import com.faire.core.context_panel.SingleProductSection
import com.faire.product.api.ProductApi
import com.faire.product.api.ProductApiV2
import com.faire.product.api.ProductPageMoreFromBrandApi
import com.faire.proto.data.BrandReviewsSortBy
import com.faire.proto.data.Disclaimer
import com.faire.proto.data.GetBrandReviewsResponse
import com.faire.proto.data.GetDefaultProductVariationsResponse
import com.faire.proto.data.GetProductsPreviewForMessengerRequest
import com.faire.proto.data.GetPublicBrandReviewsSummaryResponse
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductPageMoreFromBrandWithLeanResponse
import com.faire.proto.data.ProductPageResponse
import com.faire.proto.data.ProductPreview
import com.faire.proto.data.ProductsResponse
import com.faire.proto.data.SortOrder
import com.faire.proto.data.TaxonomyType
import com.faire.users.AbstractUserTester
import com.faire.users.RetailerUserTester

fun RetailerUserTester.getProductFromV2ApiInV1Format(productToken: String): Product {
    return getLeanProductResponseFieldsByToken(
        productToken,
    ).products.getValue(productToken)
}

fun AbstractUserTester.getProductsPreviewForMessenger(
    vararg productTokens: String,
): List<ProductPreview> {
    return api<ProductApi>().getProductsPreviewForMessenger(
        request = GetProductsPreviewForMessengerRequest(
            productTokens = productTokens.toList(),
        ),
    ).productPreviews
}

fun AbstractUserTester.getSingleProductContextPanel(productToken: Token<PRODUCT>): SingleProductSection {
    return api<ProductApi>().getSingleProductContextPanel(productToken).productSection!!
}

fun AbstractUserTester.getRetailerPdpResponseByToken(
    productToken: String,
): ProductPageResponse {
    return api<ProductApiV2>().getProduct(
        productToken.toToken(),
    )
}

fun AbstractUserTester.getProductPageMoreFromBrandWithLeanResponse(
    productToken: String,
    maxResults: Int? = null,
    referringProductBasedCollectionToken: Token<PRODUCT_BASED_COLLECTION>? = null,
): ProductPageMoreFromBrandWithLeanResponse {
    return api<ProductPageMoreFromBrandApi>().getProductPageMoreFromBrand(
        productToken.toToken(),
        maxResults,
        referringProductBasedCollectionToken,
    )
}

/** Fetch the product response from the new pdp endpoint and map back into the original endpoint */
fun AbstractUserTester.getLeanProductResponseFieldsByToken(
    productToken: String,
): ProductsResponse {
    val leanResponse = getRetailerPdpResponseByToken(
        productToken,
    )
    return PdpApiTestUtils.convertLeanPdpProtoToProductsProto(leanResponse)
}

fun AbstractUserTester.getPublicBrandReviewSummaryForProduct(
    productToken: String,
): GetPublicBrandReviewsSummaryResponse {
    return api<ProductApi>().getBrandReviewsSummaryForProduct(productToken.toToken())
}

fun AbstractUserTester.getBrandReviewsForProduct(
    productToken: String,
    sortOrder: SortOrder? = null,
    sortBy: BrandReviewsSortBy? = null,
    page: Int? = null,
    pageSize: Int? = null,
    rating: Int? = null,
    viewAsRetailer: Boolean? = null,
): GetBrandReviewsResponse {
    return api<ProductApi>().getBrandReviewsForProduct(
        productToken = productToken.toToken(),
        requestedSortOrder = sortOrder,
        requestedSortBy = sortBy,
        requestedPage = page,
        requestedPageSize = pageSize,
        requestedRating = rating,
        viewAsRetailer = viewAsRetailer,
    )
}

fun AbstractUserTester.getDefaultProductVariations(
    taxonomyTypeToken: String?,
): GetDefaultProductVariationsResponse {
    return api<ProductApi>().getDefaultProductVariations(
        taxonomyTypeToken?.toToken(),
    )
}

fun AbstractUserTester.getDisclaimers(productToken: String): List<Disclaimer> {
    return this.getRetailerPdpResponseByToken(productToken.toToken<PRODUCT>().id).product!!.messages!!.disclaimers
}

fun AbstractUserTester.getProductTaxonomyType(productTokenStr: String): TaxonomyType {
    return getRetailerPdpResponseByToken(productTokenStr).product!!.details!!.taxonomyType!!
}

fun AbstractUserTester.getOnlyProductOption(productTokenStr: String): ProductOption {
    return getRetailerPdpResponseByToken(productTokenStr).product!!.options.values.single()
}

fun AbstractUserTester.getPrepackProductOptionByProductToken(productTokenStr: String): ProductOption {
    return getRetailerPdpResponseByToken(productTokenStr)
        .product!!.options.values.single { it.type == ProductOption.Type.PRE_PACK }
}

fun AbstractUserTester.getProductState(productTokenStr: String): Product.State? {
    return getRetailerPdpResponseByToken(productTokenStr).product!!.state
}
