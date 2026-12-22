package com.faire.brand.about

import com.faire.brand.about.producer_qualifiers.BrandDescription
import com.faire.brand.about.producer_qualifiers.BrandVideoTokens
import com.faire.brand.about.producer_qualifiers.EnrichedBrandVideos
import com.faire.brand.about.producer_qualifiers.VideoViewCounts
import com.faire.brand.about.producer_qualifiers.ViewedVideoTokens
import com.faire.brand.header.CanMessageBrandProducer
import com.faire.brand.header.producer_qualifiers.CanMessageBrand
import com.faire.brand.shared.BrandSampleProgramProducer
import com.faire.brand.shared.HasPreviousOrdersProducer
import com.faire.brand.shared.IsShowroomBrandProducer
import com.faire.brand.shared.producer_qualifiers.HasPreviousOrders
import com.faire.brand.shared.producer_qualifiers.IsShowroomBrand
import com.faire.brand_view.BrandViewAboutResponse
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.session.SessionData
import com.faire.producers.api.Dependency
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.Brand

/**
 * Every producer of the `/about` response. The graph that depends on this composite supplies [brandToken], [brand]
 * and [sessionData].
 */
@Dependency(BrandAboutEnrichedVideosProducer::class, EnrichedBrandVideos::class)
@Dependency(BrandAboutInformationEntriesProducer::class)
@Dependency(BrandAboutVideoTokensProducer::class, BrandVideoTokens::class)
@Dependency(BrandAboutVideoViewCountsProducer::class, VideoViewCounts::class)
@Dependency(BrandAboutVideosProducer::class)
@Dependency(BrandAboutViewedVideoTokensProducer::class, ViewedVideoTokens::class)
@Dependency(BrandDescriptionProducer::class, BrandDescription::class)
@Dependency(BrandSampleProgramProducer::class)
@Dependency(BrandViewAboutResponseProducer::class)
@Dependency(CanMessageBrandProducer::class, CanMessageBrand::class)
@Dependency(HasPreviousOrdersProducer::class, HasPreviousOrders::class)
@Dependency(IsShowroomBrandProducer::class, IsShowroomBrand::class)
interface BrandViewAboutComposite : Producer {
    @Produces
    fun produces(
        brandToken: Token<BRAND>,
        brand: Brand,
        sessionData: SessionData,
    ): BrandViewAboutResponse
}
