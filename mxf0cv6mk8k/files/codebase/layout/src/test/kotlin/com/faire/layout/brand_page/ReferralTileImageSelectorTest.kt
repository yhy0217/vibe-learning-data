package com.faire.layout.brand_page

import com.faire.brand.cache.BrandsCache
import com.faire.category.FakeCategoryTree
import com.faire.category.FakeCategoryTreeService
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.images.ImageTags.SQUARE_CATEGORY_IMAGE_TAG
import com.faire.layout.brand_page.referral_tile.ReferralTileCandidate
import com.faire.layout.brand_page.referral_tile.ReferralTileImageFallbackMetric
import com.faire.layout.brand_page.referral_tile.ReferralTileImageSelector
import com.faire.layout.brand_page.referral_tile.ReferralTileRowContext
import com.faire.layout.brand_page.referral_tile.ReferralTileSourceType
import com.faire.proto.data.Brand.PrimaryCategory
import com.faire.proto.data.Category
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.Image
import com.faire.proto.data.ReferralCandidate
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

private val BRAND_TOKEN = Token.generate<BRAND>()
private val BRAND_SQUARE = ReferralCandidate.HeroImageType.BRAND_SQUARE_IMAGE

@ExtendWith(TestMetricsExtension::class)
@TagProductArea(ProductArea.R2B_REFERRALS)
internal class ReferralTileImageSelectorTest {
    private val footwear = category(
        "footwear",
        category("footwear|mens", category("footwear|mens|boots"), category("footwear|mens|sneakers")),
        category("footwear|womens", category("footwear|womens|boots")),
    )
    private val women = category(
        "women",
        category("women|accessories", category("women|accessories|bags")),
        category("women|apparel", category("women|apparel|dresses")),
        category("women|footwear", category("women|footwear|boots")),
    )
    private val homeLiving = category(
        "home_living",
        category("home_living|bath"),
        category("home_living|wall_decor"),
        category("home_living|kitchen"),
    )
    private val categoryTreeService = FakeCategoryTreeService(FakeCategoryTree(generalCategories = listOf(footwear, women, homeLiving)))
    private val brandsCache = mockk<BrandsCache>()
    private val selector = ReferralTileImageSelector(categoryTreeService, brandsCache)

    @Test
    fun `a footwear hero gets its C1 image, both C2s and the first C3`() {
        assertThat(selector.select(candidate(hero = imageOf("footwear"))).tokens())
            .containsExactly("footwear", "footwear|mens", "footwear|womens", "footwear|mens|boots")
        assertNoFallback()
    }

    @Test
    fun `a women hero gets its C1 image and three C2s`() {
        assertThat(selector.select(candidate(hero = imageOf("women"))).tokens())
            .containsExactly("women", "women|accessories", "women|apparel", "women|footwear")
    }

    @Test
    fun `a brand square gets the square, then the brand's primary category C1 image and two C2s`() {
        givenPrimaryCategory(PrimaryCategory.FOOTWEAR)

        assertThat(selector.select(candidate(hero = imageOf("square"), heroType = BRAND_SQUARE)).tokens())
            .containsExactly("square", "footwear", "footwear|mens", "footwear|womens")
    }

    @Test
    fun `a brand square with OTHER_CATEGORY gets Home Decor images`() {
        givenPrimaryCategory(PrimaryCategory.OTHER_CATEGORY)

        assertThat(selector.select(candidate(hero = imageOf("square"), heroType = BRAND_SQUARE)).tokens())
            .containsExactly("square", "home_living", "home_living|bath", "home_living|wall_decor")
    }

    @Test
    fun `a brand square without a primary category gets Home Decor images`() {
        every { brandsCache.getNonLocalizedBrands(listOf(BRAND_TOKEN)) } returns mapOf()

        assertThat(selector.select(candidate(hero = imageOf("square"), heroType = BRAND_SQUARE)).tokens())
            .containsExactly("square", "home_living", "home_living|bath", "home_living|wall_decor")
    }

    @Test
    fun `missing and duplicate images that leave fewer than four count a fallback and select nothing`() {
        val sparse = category("pets", category("pets|cats"), category("pets|dogs", imageToken = "pets"), category("pets|other", imageToken = null))
        categoryTreeService.categoryTree = FakeCategoryTree(generalCategories = listOf(sparse))

        assertThat(selector.select(candidate(hero = imageOf("pets")))).isNull()
        assertFallback(ReferralTileImageFallbackMetric.Reason.TOO_FEW_IMAGES)
    }

    @Test
    fun `a tree without the C1 counts a fallback and selects nothing`() {
        categoryTreeService.categoryTree = FakeCategoryTree(generalCategories = listOf(women))
        givenPrimaryCategory(PrimaryCategory.OTHER_CATEGORY)

        assertThat(selector.select(candidate(hero = imageOf("square"), heroType = BRAND_SQUARE))).isNull()
        assertFallback(ReferralTileImageFallbackMetric.Reason.C1_NOT_FOUND)
    }

    private fun givenPrimaryCategory(primaryCategory: PrimaryCategory) {
        every { brandsCache.getNonLocalizedBrands(listOf(BRAND_TOKEN)) } returns
            mapOf(BRAND_TOKEN to mockk { every { this@mockk.primaryCategory } returns primaryCategory })
    }

    private fun assertFallback(reason: ReferralTileImageFallbackMetric.Reason) {
        assertThatMetric(ReferralTileImageFallbackMetric)
            .withLabels(ReferralTileImageFallbackMetric.Labels.REASON withValue reason)
            .hasCountOf(1)
            .recordedNoOtherMetrics()
    }

    private fun assertNoFallback() {
        assertThatMetric(ReferralTileImageFallbackMetric).withAnyLabels().recordedNoMetrics()
    }

    private fun List<Image>?.tokens(): List<String?>? = this?.map { it.token }

    private fun category(path: String, vararg subCategories: Category, imageToken: String? = path): Category = Category(
        pathIdentifier = path,
        treeLevel = path.count { it == '|' } + 1,
        images = listOfNotNull(imageToken?.let { Image(token = it, tags = listOf(SQUARE_CATEGORY_IMAGE_TAG)) }),
        subCategories = subCategories.toList(),
    )

    private fun imageOf(token: String): Image = Image(token = token, tags = listOf(SQUARE_CATEGORY_IMAGE_TAG))

    private fun candidate(
        hero: Image,
        heroType: ReferralCandidate.HeroImageType = ReferralCandidate.HeroImageType.BRAND_CATEGORY,
    ): ReferralTileCandidate = ReferralTileCandidate(
        displayName = "Juniper & Co",
        inputRequired = false,
        heroImage = hero,
        avatarImage = null,
        maxReward = FaireMoney(amountCents = 100_000, currency = "USD"),
        priorReferralSentAt = null,
        row = ReferralTileRowContext(
            entityType = ReferralCandidate.EntityType.BRAND,
            entityToken = BRAND_TOKEN.id,
            etlRunAt = null,
            sourceType = ReferralTileSourceType.POS_TABLE,
            heroImageType = heroType,
            serverRankIndex = null,
        ),
    )
}
