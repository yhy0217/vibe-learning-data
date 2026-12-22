package com.faire.layout

import com.faire.brand_view.BrandViewAboutResponse
import com.faire.brand_view.BrandViewHeaderResponse
import com.faire.brand_view.GetShippingDetailsForAddressResponse
import com.faire.common.grpc.TestGrpcCall
import com.faire.layout.services.GetBrandPageAboutRequest
import com.faire.layout.services.GetBrandPageHeaderRequest
import com.faire.layout.services.GetBrandPageSDUIRequest
import com.faire.layout.services.GetBrandPageShippingDetailsRequest
import com.faire.layout.services.GetBrowsePageByPlacementRequest
import com.faire.layout.services.GetBrowsePageRequest
import com.faire.layout.services.GetBrowseTabSDUIRequest
import com.faire.layout.services.GetCartListSDUIRequest
import com.faire.layout.services.GetCategoryPageNavigationTreeRequest
import com.faire.layout.services.GetHomepageSDUIRequest
import com.faire.layout.services.GetLayoutServiceSDUIFilteredComponentsRequest
import com.faire.layout.services.GetLayoutServiceSDUIFiltersRequest
import com.faire.layout.services.GetProductDetailPageRequest
import com.faire.layout.services.GetProductPromoMessagesRequest
import com.faire.layout.services.GetSeeMoreRequest
import com.faire.layout.services.LayoutServiceRPCClient
import com.faire.proto.data.BrandPageLayoutRequest
import com.faire.proto.data.BrandPageLayoutResponse
import com.faire.proto.data.CategoryPageLayoutRequest
import com.faire.proto.data.CategoryPageLayoutResponse
import com.faire.proto.data.DiscoverPageFilteredSectionsRequest
import com.faire.proto.data.DiscoverPageFilteredSectionsResponse
import com.faire.proto.data.DiscoverPageLayoutRequest
import com.faire.proto.data.DiscoverPageLayoutResponse
import com.faire.proto.data.GetLoggedOutRelatedSearchContentRequest
import com.faire.proto.data.GetLoggedOutRelatedSearchContentResponse
import com.faire.proto.data.GetSDUIFilteredComponentsResponse
import com.faire.proto.data.GetSDUIFiltersResponse
import com.faire.proto.data.GetSearchPageProductTilesRequest
import com.faire.proto.data.GetSearchPageProductTilesResponse
import com.faire.proto.data.NavigationTree
import com.faire.proto.data.ProductPageLayoutRequest
import com.faire.proto.data.ProductPageLayoutResponse
import com.faire.proto.data.ProductPageMoreFromBrandWithLeanResponse
import com.faire.proto.data.ProductPageResponse
import com.faire.proto.data.ProductPromoMessagesResponse
import com.faire.proto.data.ViewLayout
import com.squareup.wire.GrpcCall
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
class FakeLayoutServiceRPCClient @Inject internal constructor() : LayoutServiceRPCClient {

    val getFilterComponentsRequests = mutableListOf<GetLayoutServiceSDUIFilteredComponentsRequest>()
    val getBrandPageLayoutRequests = mutableListOf<BrandPageLayoutRequest>()
    val getProductDetailPageRequests = mutableListOf<GetProductDetailPageRequest>()
    val getProductPromoMessagesRequests = mutableListOf<GetProductPromoMessagesRequest>()

    override fun GetSDUIFilteredComponents():
        GrpcCall<GetLayoutServiceSDUIFilteredComponentsRequest, GetSDUIFilteredComponentsResponse> {
        return TestGrpcCall.makeGrpcCall { request ->
            getFilterComponentsRequests.add(request)
            GetSDUIFilteredComponentsResponse()
        }
    }

    override fun GetSDUIFilters(): GrpcCall<GetLayoutServiceSDUIFiltersRequest, GetSDUIFiltersResponse> {
        return TestGrpcCall.makeGrpcCall { GetSDUIFiltersResponse() }
    }

    override fun GetDiscoverPageLayout(): GrpcCall<DiscoverPageLayoutRequest, DiscoverPageLayoutResponse> {
        return TestGrpcCall.makeGrpcCall { DiscoverPageLayoutResponse() }
    }

    override fun GetBrandPageLayout(): GrpcCall<BrandPageLayoutRequest, BrandPageLayoutResponse> {
        return TestGrpcCall.makeGrpcCall { request ->
            getBrandPageLayoutRequests.add(request)
            BrandPageLayoutResponse()
        }
    }

    override fun GetDiscoverPageFilteredSections(): GrpcCall<
        DiscoverPageFilteredSectionsRequest,
        DiscoverPageFilteredSectionsResponse,
        > {
        return TestGrpcCall.makeGrpcCall { DiscoverPageFilteredSectionsResponse() }
    }

    override fun GetLoggedOutFetchSearchPageProductTiles(): GrpcCall<
        GetSearchPageProductTilesRequest,
        GetSearchPageProductTilesResponse,
        > {
        TODO("Not yet implemented")
    }

    override fun GetLoggedOutRelatedSearchContent(): GrpcCall<
        GetLoggedOutRelatedSearchContentRequest,
        GetLoggedOutRelatedSearchContentResponse,
        > {
        TODO("Not yet implemented")
    }

    override fun GetBrandPageSDUI(): GrpcCall<GetBrandPageSDUIRequest, ViewLayout> {
        return TestGrpcCall.makeGrpcCall { ViewLayout() }
    }

    override fun GetBrandPageHeader(): GrpcCall<GetBrandPageHeaderRequest, BrandViewHeaderResponse> {
        return TestGrpcCall.makeGrpcCall { BrandViewHeaderResponse() }
    }

    override fun GetBrandPageAbout(): GrpcCall<GetBrandPageAboutRequest, BrandViewAboutResponse> {
        return TestGrpcCall.makeGrpcCall { BrandViewAboutResponse() }
    }

    override fun GetBrandPageShippingDetails(): GrpcCall<GetBrandPageShippingDetailsRequest, GetShippingDetailsForAddressResponse> {
        return TestGrpcCall.makeGrpcCall { GetShippingDetailsForAddressResponse() }
    }

    override fun GetProductPageLayout(): GrpcCall<ProductPageLayoutRequest, ProductPageLayoutResponse> {
        return TestGrpcCall.makeGrpcCall { ProductPageLayoutResponse() }
    }

    override fun GetProductDetailPage(): GrpcCall<GetProductDetailPageRequest, ProductPageResponse> {
        return TestGrpcCall.makeGrpcCall { request ->
            getProductDetailPageRequests.add(request)
            ProductPageResponse()
        }
    }

    override fun GetProductPromoMessages():
        GrpcCall<GetProductPromoMessagesRequest, ProductPromoMessagesResponse> {
        return TestGrpcCall.makeGrpcCall { request ->
            getProductPromoMessagesRequests.add(request)
            ProductPromoMessagesResponse()
        }
    }

    override fun GetProductPageMiniShop(): GrpcCall<ProductPageLayoutRequest, ProductPageMoreFromBrandWithLeanResponse> {
        return TestGrpcCall.makeGrpcCall { ProductPageMoreFromBrandWithLeanResponse() }
    }

    override fun GetHomepageSDUI(): GrpcCall<GetHomepageSDUIRequest, ViewLayout> {
        return TestGrpcCall.makeGrpcCall { ViewLayout() }
    }

    override fun GetCategoryPage(): GrpcCall<CategoryPageLayoutRequest, CategoryPageLayoutResponse> {
        return TestGrpcCall.makeGrpcCall { CategoryPageLayoutResponse() }
    }

    override fun GetCategoryPageNavigationTree(): GrpcCall<GetCategoryPageNavigationTreeRequest, NavigationTree> {
        return TestGrpcCall.makeGrpcCall { NavigationTree() }
    }

    override fun GetBrowsePage(): GrpcCall<GetBrowsePageRequest, ViewLayout> {
        return TestGrpcCall.makeGrpcCall { ViewLayout() }
    }

    override fun GetBrowsePageByPlacement(): GrpcCall<GetBrowsePageByPlacementRequest, ViewLayout> {
        return TestGrpcCall.makeGrpcCall { ViewLayout() }
    }

    override fun GetBrowseTabSDUI(): GrpcCall<GetBrowseTabSDUIRequest, ViewLayout> {
        return TestGrpcCall.makeGrpcCall { ViewLayout() }
    }

    override fun GetCartListSDUI(): GrpcCall<GetCartListSDUIRequest, ViewLayout> {
        return TestGrpcCall.makeGrpcCall { ViewLayout() }
    }

    override fun GetSeeMore(): GrpcCall<GetSeeMoreRequest, ViewLayout> {
        return TestGrpcCall.makeGrpcCall { ViewLayout() }
    }
}
