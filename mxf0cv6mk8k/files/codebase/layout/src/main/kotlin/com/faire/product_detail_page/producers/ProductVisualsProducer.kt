package com.faire.product_detail_page.producers

import com.faire.badges.GuidepostSetting
import com.faire.core.session.SessionData
import com.faire.images.ProductImageViews
import com.faire.images.asProductImageCandidates
import com.faire.images.shouldShowVerticalImage
import com.faire.images.to3x4Image
import com.faire.pdp.PdpSetting.DISABLE_PDP_VERTICAL_IMAGE_261014
import com.faire.pdp.producers.ClientRendersVerticalImagery
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.producers.api.RunOnRequestThread
import com.faire.product_detail_page.producers.qualifiers.IsProductEligibleForVerticalImagery
import com.faire.proto.badges.Badge
import com.faire.proto.badges.BadgeList
import com.faire.proto.data.ProductPageResponse.PdpProduct
import com.faire.proto.video.ProductVideo
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton
import com.faire.images.ProductImageOrderingAndSelection as ProductImages

/**
 * Reads its images off `LayoutProduct` where the monolith reads the `Product` proto. The image ordering and the
 * 3x4 conversion are unaffected: both carry the same `Image` proto, so [asProductImageCandidates] and
 * [to3x4Image] see identical input and the replica's declared image order is what gets sorted.
 */
@Singleton
@RunOnRequestThread
internal class ProductVisualsProducer @Inject constructor(
    private val settings: Settings,
) : Producer {
    @Produces
    fun produces(
        sessionData: SessionData,
        baseProductData: BaseProductProducer.BaseProductData,
        badgeList: BadgeList?,
        videos: List<ProductVideo>,
        @IsProductEligibleForVerticalImagery isProductEligibleForVerticalImagery: Boolean,
        @ClientRendersVerticalImagery clientRendersVerticalImagery: Boolean,
    ): PdpProduct.Visuals {
        val productImages = baseProductData.product.images
        val retailerToken = sessionData.retailerToken
        val badges: List<Badge>? = if (sessionData.isEmployeeImpersonating &&
            retailerToken != null &&
            settings.get(retailerToken, GuidepostSetting.DEBUG_BADGES_ENABLED)
        ) {
            badgeList?.badges
        } else {
            badgeList?.badges?.filter { it.displayToUser ?: false }
        }

        val sortedProductImages = ProductImages.orderImages(
            candidates = productImages.asProductImageCandidates(ProductImages.Relationship.DIRECT_PRODUCT),
            ordering = ProductImages.Ordering.HERO_FIRST_INPUT_ORDER,
            imageView = ProductImageViews.protoImage,
        )

        val showVerticalImage = !settings.get(sessionData, DISABLE_PDP_VERTICAL_IMAGE_261014) &&
            isProductEligibleForVerticalImagery &&
            sortedProductImages.shouldShowVerticalImage()
        val images = if (showVerticalImage && clientRendersVerticalImagery) {
            sortedProductImages.map { image ->
                image.to3x4Image()
            }
        } else {
            sortedProductImages
        }

        return PdpProduct.Visuals(
            badges = badges ?: listOf(),
            images = images,
            videos = videos,
            showVerticalImage = showVerticalImage,
            clientRendersVerticalImage = clientRendersVerticalImagery,
        )
    }
}
