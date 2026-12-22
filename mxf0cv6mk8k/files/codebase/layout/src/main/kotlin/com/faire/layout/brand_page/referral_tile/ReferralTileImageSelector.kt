package com.faire.layout.brand_page.referral_tile

import com.faire.brand.cache.BrandsCache
import com.faire.category.CategoryTreeService
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.getFirstImageByTags
import com.faire.core.protos.getImagesByTags
import com.faire.images.ImageTags.SQUARE_CATEGORY_IMAGE_TAG
import com.faire.layout.brand_page.referral_tile.ReferralTileImageFallbackMetric.Reason
import com.faire.proto.data.Brand.PrimaryCategory
import com.faire.proto.data.Category
import com.faire.proto.data.Image
import com.faire.proto.data.ReferralCandidate
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val IMAGE_COUNT = 4
private const val DEFAULT_C1_PATH = "home_living"

private val PRIMARY_CATEGORY_C1_PATHS = mapOf(
    PrimaryCategory.ACCESSORIES to "accessories",
    PrimaryCategory.APPAREL to "apparel",
    PrimaryCategory.BEAUTY_WELLNESS to "beauty_wellness",
    PrimaryCategory.BOOKS to "books",
    PrimaryCategory.FOOD_DRINK to "food_drink",
    PrimaryCategory.FOOTWEAR to "footwear",
    PrimaryCategory.HOME_DECOR to "home_living",
    PrimaryCategory.JEWELRY to "jewelry",
    PrimaryCategory.KIDS_BABY to "kids_baby",
    PrimaryCategory.KIDS_BABY_APPAREL to "kids_baby",
    PrimaryCategory.KIDS_BABY_NON_APPAREL to "kids_baby",
    PrimaryCategory.MENS_ACCESSORIES to "men",
    PrimaryCategory.MENS_APPAREL to "men",
    PrimaryCategory.PAPER_NOVELTY to "paper_novelty",
    PrimaryCategory.PETS to "pets",
    PrimaryCategory.WOMENS_ACCESSORIES to "women",
    PrimaryCategory.WOMENS_APPAREL to "women",
)

/**
 * Picks the four images of the immersive referral tile, main image first: the hero, then the C1's square tile, then
 * its C2 tiles, then its C3 tiles, skipping duplicates. The C1 is the one whose tile is the hero, else the brand's
 * primary category's, else Home Decor. Returns null when four distinct images don't exist.
 */
@Singleton
@TagProductArea(ProductArea.R2B_REFERRALS)
internal class ReferralTileImageSelector @Inject constructor(
    private val categoryTreeService: CategoryTreeService,
    private val brandsCache: BrandsCache,
) {
    fun select(candidate: ReferralTileCandidate): List<Image>? {
        val c1s = categoryTreeService.getTree().generalCategories.filter { it.treeLevel == 1 }
        fun c1At(path: String?): Category? = path?.let { c1s.firstOrNull { c1 -> c1.pathIdentifier == it } }
        val c1 = c1s.firstOrNull { c1 -> c1.squareImages().any { it.token == candidate.heroImage.token } }
            ?: c1At(primaryCategoryC1Path(candidate.row))
            ?: c1At(DEFAULT_C1_PATH)
            ?: return fallback(Reason.C1_NOT_FOUND)
        val c2s = c1.subCategories
        val images = sequenceOf(candidate.heroImage, c1.squareImage())
            .plus(c2s.asSequence().map { it.squareImage() })
            .plus(c2s.asSequence().flatMap { it.subCategories }.map { it.squareImage() })
            .filterNotNull()
            .distinctBy { it.token }
            .take(IMAGE_COUNT)
            .toList()
        return images.takeIf { it.size == IMAGE_COUNT } ?: fallback(Reason.TOO_FEW_IMAGES)
    }

    private fun primaryCategoryC1Path(row: ReferralTileRowContext): String? {
        if (row.entityType != ReferralCandidate.EntityType.BRAND) return null
        val brandToken = row.entityToken.toToken<BRAND>()
        val primaryCategory = brandsCache.getNonLocalizedBrands(listOf(brandToken))[brandToken]?.primaryCategory
        return PRIMARY_CATEGORY_C1_PATHS[primaryCategory]
    }

    private fun fallback(reason: Reason): List<Image>? {
        ReferralTileImageFallbackMetric.increment(ReferralTileImageFallbackMetric.Labels.REASON withValue reason)
        return null
    }

    private fun Category.squareImages(): List<Image> = getImagesByTags(listOf(SQUARE_CATEGORY_IMAGE_TAG), logOnMiss = false)

    private fun Category.squareImage(): Image? = getFirstImageByTags(listOf(SQUARE_CATEGORY_IMAGE_TAG), logOnMiss = false)
}
