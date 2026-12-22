package com.faire.brand.about

import com.faire.brand.about.BrandAboutVideosProducer.BrandAboutVideoData
import com.faire.brand.about.producer_qualifiers.BrandDescription
import com.faire.brand.about.producer_qualifiers.EnrichedBrandVideos
import com.faire.brand.header.producer_qualifiers.CanMessageBrand
import com.faire.brand.shared.producer_qualifiers.HasPreviousOrders
import com.faire.brand.shared.producer_qualifiers.IsShowroomBrand
import com.faire.brand_view.BrandViewAboutResponse
import com.faire.brand_view.BrandViewAboutResponse.BrandInformationEntry
import com.faire.common.SupportArticle
import com.faire.common.UrlFactory
import com.faire.localization.StringTranslator
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.Brand
import com.faire.proto.data.BrandSocialMediaInfo
import com.faire.proto.data.UserTranslatedString
import com.faire.proto.samples.BrandSampleProgram
import com.faire.video.SocialMediaVideoUtils
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
class BrandViewAboutResponseProducer @Inject internal constructor(
    private val urlFactoryBuilderProvider: UrlFactory.Builder.Provider,
    private val stringTranslator: StringTranslator,
) : Producer {
    @Produces
    fun produce(
        brand: Brand,
        @BrandDescription brandDescription: UserTranslatedString?,
        @IsShowroomBrand isShowroomBrand: Boolean,
        @EnrichedBrandVideos brandAboutVideoData: BrandAboutVideoData,
        @HasPreviousOrders hasPreviousOrders: Boolean,
        @CanMessageBrand canMessageBrand: Boolean,
        brandSampleProgram: BrandSampleProgram?,
        brandInformationEntries: List<BrandInformationEntry>,
    ): BrandViewAboutResponse {
        val urlFactory = urlFactoryBuilderProvider.get().build(viewOnTheWeb = true)

        return BrandViewAboutResponse(
            brandName = brand.name,
            brandToken = brand.token,
            profileImage = brand.profileImage,
            coverImage = brand.bannerImage,
            brandDescription = brandDescription,
            isTopShop = brand.isTopShop,
            brandValueTags = brand.tags,
            storyImages = brand.storyImages,
            instagramHandle = brand.instagramHandle,
            badges = brand.badges,
            isShowroomBrand = isShowroomBrand,
            brandVideos = brandAboutVideoData.brandVideos,
            brandVideoPaginationData = brandAboutVideoData.brandVideoPaginationData,
            hasPreviousOrders = hasPreviousOrders,
            brandInformationEntries = brandInformationEntries,
            canMessageBrand = canMessageBrand,
            canRequestSamples = brandSampleProgram?.isSamplesEnabledForSession == true,
            brandSocialMediaInfo = BrandSocialMediaInfo(
                videoUrl = brand.videoUrl,
                videoThumbnailUrl = SocialMediaVideoUtils.getVideoThumbnailUrl(brand.videoUrl),
            ),
            learnMoreBrandTagsHelpCenterLink = urlFactory.supportArticle(SupportArticle.BRAND_TAGS).toString(),
            learnMoreBrandTagsCopy = stringTranslator.get("brand_values.learn_more"),
        )
    }
}
