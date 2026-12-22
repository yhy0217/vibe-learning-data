package com.faire.layout.brand_page.producers

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.brand_page.BrandPageBrandsWithSimilarAttributesSduiRecommender
import com.faire.layout.brand_page.BrandPageBrandsYouMayLikeProductsProducer
import com.faire.layout.brand_page.BrandPageBrandsYouMayLikeRecommendationProducer
import com.faire.layout.brand_page.BrandPageBrandsYouMayLikeSduiRecommender
import com.faire.layout.brand_page.BrandPageBrandsYouMayLikeWithProductsRecommendationProducer
import com.faire.layout.brand_page.BrandPageFaireSourceMiniShopProductGridSduiRecommender
import com.faire.layout.brand_page.BrandPageFeedGridRecommender
import com.faire.layout.brand_page.BrandPageFeedNavCarouselRecommender
import com.faire.layout.brand_page.BrandPageFeedResultsHeaderRecommender
import com.faire.layout.brand_page.BrandPagePopularWithStoresLikeYoursSduiRecommender
import com.faire.layout.brand_page.BrandPagePosProductsYouMightKnowSduiRecommender
import com.faire.layout.brand_page.BrandPageProductsYouMightKnowSduiRecommender
import com.faire.layout.brand_page.BrandPageSimilarProductsFromOtherBrandsSduiRecommender
import com.faire.layout.brand_page.producers.qualifiers.FilterKeys
import com.faire.layout.brand_page.producers.qualifiers.ImageCarouselEnabled
import com.faire.layout.brand_page.producers.qualifiers.PageNumber
import com.faire.layout.brand_page.producers.qualifiers.PageSize
import com.faire.layout.brand_page.producers.qualifiers.RequestId
import com.faire.layout.brand_page.producers.qualifiers.RequestedPageSize
import com.faire.layout.brand_page.producers.qualifiers.SearchQuery
import com.faire.layout.brand_page.referral_tile.BrandPageReferralTileProducer
import com.faire.layout_compiler.producers.BaseLayoutCompilerSubgraph
import com.faire.layout_compiler.producers.LayoutCompilerExecutor
import com.faire.layout_compiler.producers.ViewLayoutProducerGraph
import com.faire.producers.api.Dependency
import com.faire.producers.api.ProducerGraph

@ProducerGraph
@TagProductArea(ProductArea.BRAND_PAGE)
@LayoutCompilerExecutor
@Dependency(BaseLayoutCompilerSubgraph::class)
@Dependency(BrandPageBrandsWithSimilarAttributesSduiRecommender::class)
@Dependency(BrandPageBrandsYouMayLikeSduiRecommender::class)
@Dependency(BrandPageBrandsYouMayLikeRecommendationProducer::class)
@Dependency(BrandPageBrandsYouMayLikeWithProductsRecommendationProducer::class)
@Dependency(BrandPageBrandsYouMayLikeProductsProducer::class)
@Dependency(BrandPageReferralTileProducer::class)
@Dependency(BrandPageFaireSourceMiniShopProductGridSduiRecommender::class)
@Dependency(BrandPageFeedBrandTokenProducer::class)
@Dependency(BrandPageFeedCatalogSearchProducer::class)
@Dependency(BrandPageFeedClientSizeProducer::class)
@Dependency(BrandPageFeedFilterKeysProducer::class, FilterKeys::class)
@Dependency(BrandPageFeedGridRecommender::class)
@Dependency(BrandPageFeedNavCarouselRecommender::class)
@Dependency(BrandPageFeedPageNumberProducer::class, PageNumber::class)
@Dependency(BrandPageFeedPlacementProducer::class)
@Dependency(BrandPageFeedRequestIdProducer::class, RequestId::class)
@Dependency(BrandPageFeedRequestInformationProducer::class)
@Dependency(BrandPageFeedRequestedPageSizeProducer::class, RequestedPageSize::class)
@Dependency(BrandPageFeedResultsHeaderRecommender::class)
@Dependency(BrandPageFeedSearchQueryProducer::class, SearchQuery::class)
@Dependency(BrandPageFeedSurfaceProducer::class)
@Dependency(BrandPageFeedUrlFactoryProducer::class)
@Dependency(BrandPageGridPageSizeProducer::class, PageSize::class)
@Dependency(BrandPageGridPageTemplatesProducer::class)
@Dependency(BrandPagePopularWithStoresLikeYoursSduiRecommender::class)
@Dependency(BrandPagePosProductsYouMightKnowSduiRecommender::class)
@Dependency(BrandPageProductsYouMightKnowSduiRecommender::class)
@Dependency(BrandPageResultsHeaderProducer::class, BrandPageResultsHeader::class)
@Dependency(BrandPageSimilarProductsFromOtherBrandsSduiRecommender::class)
@Dependency(GatesProducer::class)
@Dependency(ImageCarouselEnabledProducer::class, ImageCarouselEnabled::class)
@Dependency(NavCarouselProducer::class)
@Dependency(NewArrivalsWindowsDecisionProducer::class)
internal interface BrandPageFeedViewLayoutProducerGraph : ViewLayoutProducerGraph
