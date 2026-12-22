package com.faire.brand_page

import com.faire.brand.BrandPageCondensedPromoInputsBuilder
import com.faire.brand.banner.BrandViewBannerBrandSpecificFaireCreditsPromoProducer
import com.faire.brand.banner.BrandViewBannerCondensedPromoBundleProducer
import com.faire.brand.banner.BrandViewBannerVolumePricingProducer
import com.faire.brand.exclusivity.BrandPageExclusivityDataProducer
import com.faire.brand.header.BrandOrderMinimumTextProducer
import com.faire.brand.header.BrandPageEvergreenFreeShippingDisplayInfoProducer
import com.faire.brand.header.BrandPageFaireFundedPromosProducer
import com.faire.brand.header.BrandPageFreeShippingDataProducer
import com.faire.brand.header.BrandViewHeaderDdpTagProducer
import com.faire.brand.header.BrandViewHeaderExclusivityTagProducer
import com.faire.brand.header.BrandViewHeaderFaireSourceTagProducer
import com.faire.brand.header.BrandViewHeaderGuaranteedFreeShippingTagProducer
import com.faire.brand.header.BrandViewHeaderInsiderTagProducer
import com.faire.brand.header.BrandViewHeaderLeadingBrandInfoTextsProducer
import com.faire.brand.header.BrandViewHeaderNewTagProducer
import com.faire.brand.header.BrandViewHeaderResponseProducer
import com.faire.brand.header.BrandViewHeaderSamplesTagProducer
import com.faire.brand.header.BrandViewHeaderSettingsProducer
import com.faire.brand.header.BrandViewHeaderShowroomTagProducer
import com.faire.brand.header.BrandViewHeaderTagsProducer
import com.faire.brand.header.BrandViewProximityInsightDecisionProducer
import com.faire.brand.header.CanMessageBrandProducer
import com.faire.brand.header.DisplayedBrandMinimumProducer
import com.faire.brand.header.EffectiveBrandMinimumProducer
import com.faire.brand.header.EmptyPromoDisplayTextsProducer
import com.faire.brand.header.HasCurrentOrUpcomingMarketPromotionProducer
import com.faire.brand.header.InsiderApplicableMembershipBenefitsProducer
import com.faire.brand.header.IsApparelBrandProducer
import com.faire.brand.header.IsFbfBenefitsRetailerProducer
import com.faire.brand.header.IsFollowingProducer
import com.faire.brand.header.MarketListBannerProducer
import com.faire.brand.promos.AbandonedCartExpiryProvider
import com.faire.brand.promos.BrandPromoStringCalculator
import com.faire.brand.promos.LayoutAbandonedCartExpiryProvider
import com.faire.brand.promos.NextOrActiveEventBrandPromoCollectionResolver
import com.faire.brand.reviews.BrandReviewSummaryProducer
import com.faire.brand.seams.BrandPageBrandSpecificCreditBalanceFetcher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.relationship_statistics.VolumePricingCreditsDynamoProvider
import com.google.inject.Injector
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import kotlin.reflect.KClass

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_PAGE_HEADER)
internal class LayoutBrandPageHeaderProducersInjectionTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var injector: Injector

    @Test
    fun `the Layout injector constructs the market promotion resolver and its producers`() {
        assertConstructible(
            NextOrActiveEventBrandPromoCollectionResolver::class,
            HasCurrentOrUpcomingMarketPromotionProducer::class,
            MarketListBannerProducer::class,
        )
    }

    @Test
    fun `the Layout injector constructs the shared header producers`() {
        assertConstructible(
            BrandOrderMinimumTextProducer::class,
            BrandPageFaireFundedPromosProducer::class,
            BrandPageFreeShippingDataProducer::class,
            BrandReviewSummaryProducer::class,
            BrandViewHeaderDdpTagProducer::class,
            BrandViewHeaderFaireSourceTagProducer::class,
            BrandViewHeaderGuaranteedFreeShippingTagProducer::class,
            BrandViewHeaderInsiderTagProducer::class,
            BrandViewHeaderLeadingBrandInfoTextsProducer::class,
            BrandViewHeaderNewTagProducer::class,
            BrandViewHeaderResponseProducer::class,
            BrandViewHeaderSamplesTagProducer::class,
            BrandViewHeaderSettingsProducer::class,
            BrandViewHeaderShowroomTagProducer::class,
            BrandViewHeaderTagsProducer::class,
            BrandViewProximityInsightDecisionProducer::class,
            CanMessageBrandProducer::class,
            DisplayedBrandMinimumProducer::class,
            EffectiveBrandMinimumProducer::class,
            EmptyPromoDisplayTextsProducer::class,
            InsiderApplicableMembershipBenefitsProducer::class,
            IsApparelBrandProducer::class,
            IsFbfBenefitsRetailerProducer::class,
            IsFollowingProducer::class,
        )
    }

    @Test
    fun `the Layout injector constructs the brand page retailer producer`() {
        assertConstructible(LayoutBrandPageRetailerProducer::class)
    }

    @Test
    fun `the Layout injector constructs the exclusivity producers, the info producer included`() {
        assertConstructible(
            LayoutBrandPageExclusivityInfoProducer::class,
            BrandPageExclusivityDataProducer::class,
            BrandViewHeaderExclusivityTagProducer::class,
        )
    }

    @Test
    fun `the Layout injector constructs the brand-specific credits promo producer`() {
        assertConstructible(BrandViewBannerBrandSpecificFaireCreditsPromoProducer::class)
    }

    @Test
    fun `the Layout injector constructs the volume pricing producer and the Dynamo provider it reads credits from`() {
        assertConstructible(
            VolumePricingCreditsDynamoProvider::class,
            BrandViewBannerVolumePricingProducer::class,
        )
    }

    @Test
    fun `the volume pricing producer reads remaining credit through the Layout credit balance fetcher`() {
        assertThat(injector.getInstance(BrandPageBrandSpecificCreditBalanceFetcher::class.java))
            .isInstanceOf(LayoutBrandPageBrandSpecificCreditBalanceFetcher::class.java)
    }

    @Test
    fun `the Layout injector constructs the promo string calculator and the producers built on it`() {
        assertConstructible(
            BrandPromoStringCalculator::class,
            BrandPageCondensedPromoInputsBuilder::class,
            BrandPageEvergreenFreeShippingDisplayInfoProducer::class,
            BrandViewBannerCondensedPromoBundleProducer::class,
        )
    }

    @Test
    fun `the Layout abandoned cart expiry provider is the one bound for the promo string calculator`() {
        assertThat(injector.getInstance(AbandonedCartExpiryProvider::class.java))
            .isInstanceOf(LayoutAbandonedCartExpiryProvider::class.java)
    }

    @Test
    fun `the Layout injector constructs both header producer graphs`() {
        assertConstructible(
            LayoutBrandPageHeaderProducerGraphImplementation::class,
            LayoutBrandPageHeaderWithPromoCardsProducerGraphImplementation::class,
        )
    }

    @Test
    fun `the header graphs are bound to their implementations`() {
        assertThat(injector.getInstance(LayoutBrandPageHeaderProducerGraph::class.java))
            .isInstanceOf(LayoutBrandPageHeaderProducerGraphImplementation::class.java)
        assertThat(injector.getInstance(LayoutBrandPageHeaderWithPromoCardsProducerGraph::class.java))
            .isInstanceOf(LayoutBrandPageHeaderWithPromoCardsProducerGraphImplementation::class.java)
    }

    private fun assertConstructible(vararg types: KClass<*>) {
        val failures = types.mapNotNull { type ->
            runCatching { injector.getInstance(type.java) }.exceptionOrNull()?.let { type.simpleName to it.message }
        }

        assertThat(failures).isEmpty()
    }
}
