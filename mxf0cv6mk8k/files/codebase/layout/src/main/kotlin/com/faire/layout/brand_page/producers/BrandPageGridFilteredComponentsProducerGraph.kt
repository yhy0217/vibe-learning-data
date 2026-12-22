package com.faire.layout.brand_page.producers

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.UrlFactory
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.core.session.SessionData
import com.faire.layout.brand_page.producers.LayoutAssemblyProducer.BrandPageGridFilteredComponentsBundle
import com.faire.layout.brand_page.producers.qualifiers.FilterKeys
import com.faire.layout.brand_page.producers.qualifiers.ImageCarouselEnabled
import com.faire.layout.brand_page.producers.qualifiers.InfiniteScrollEnabled
import com.faire.layout.brand_page.producers.qualifiers.PageNumber
import com.faire.layout.brand_page.producers.qualifiers.PageSize
import com.faire.layout.brand_page.producers.qualifiers.RequestId
import com.faire.layout.brand_page.producers.qualifiers.RequestedPageSize
import com.faire.layout.brand_page.producers.qualifiers.ReturnRetrievalAndRankingDebugInfo
import com.faire.layout.brand_page.producers.qualifiers.SearchQuery
import com.faire.producers.api.Dependency
import com.faire.producers.api.Producer
import com.faire.producers.api.ProducerGraph
import com.faire.producers.api.ProducerGraphExecutorQualifier
import com.faire.producers.api.Produces
import com.faire.proto.data.GetBrandPageSDUIFilteredComponentsRequest
import com.faire.proto.data.GetBrandPageSDUIRefinementsRequest
import com.faire.proto.data.SearchMakerProductsRequest
import com.faire.proto.data.SearchRequestReferrer
import jakarta.inject.Qualifier

@ProducerGraph
@TagProductArea(ProductArea.BRAND_PAGE)
@BrandPageGridGraphExecutor
@Dependency(BrandPageGridPageSizeProducer::class, PageSize::class)
@Dependency(BrandPageGridPageTemplatesProducer::class)
@Dependency(BrandPageInfiniteScrollEnabledProducer::class, InfiniteScrollEnabled::class)
@Dependency(BrandPageProductTilesProducer::class)
@Dependency(BrandPageResultsHeaderProducer::class, BrandPageResultsHeader::class)
@Dependency(BrandProductSearchProducer::class)
@Dependency(GatesProducer::class)
@Dependency(ImageCarouselEnabledProducer::class, ImageCarouselEnabled::class)
@Dependency(LayoutAssemblyProducer::class)
@Dependency(NavCarouselProducer::class)
@Dependency(NewArrivalsWindowsDecisionProducer::class)
@Dependency(ProductTileComponentsProducer::class)
@Dependency(RenderedGridTilesProducer::class)
internal interface BrandPageGridFilteredComponentsProducerGraph : Producer {
    @Produces
    fun produce(
        brandToken: Token<BRAND>,
        @PageNumber pageNumber: Long,
        @RequestedPageSize requestedPageSize: Long?,
        @SearchQuery query: String?,
        @FilterKeys filterKeys: List<String>,
        rankingBoost: SearchMakerProductsRequest.RankingBoost?,
        @ReturnRetrievalAndRankingDebugInfo returnRetrievalAndRankingDebugInfo: Boolean,
        referrer: SearchRequestReferrer?,
        sessionData: SessionData,
        requestInformation: RequestInformation,
        urlFactory: UrlFactory,
        @RequestId requestId: String,
        clientSize: GetBrandPageSDUIRefinementsRequest.ClientSize?,
        surface: GetBrandPageSDUIFilteredComponentsRequest.Surface?,
    ): BrandPageGridFilteredComponentsBundle
}

@Qualifier
@ProducerGraphExecutorQualifier
@Retention(AnnotationRetention.RUNTIME)
@Target(AnnotationTarget.FUNCTION, AnnotationTarget.CLASS, AnnotationTarget.VALUE_PARAMETER)
internal annotation class BrandPageGridGraphExecutor
