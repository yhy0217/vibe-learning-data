package com.faire.brand_page

import com.faire.brand.about.BrandViewAboutProducerGraphExecutor
import com.faire.brand.header.BrandViewHeaderProducerGraphExecutor
import com.faire.brand.header.BrandViewHeaderWithPromoCardsProducerGraphExecutor
import com.faire.brand.seams.BrandPageBrandDescriptionFetcher
import com.faire.brand.seams.BrandPageBrandSpecificCreditBalanceFetcher
import com.faire.brand.seams.BrandPageBrandVideoFetcher
import com.faire.brand.seams.BrandPageFaireFundedPromoDataLoader
import com.faire.brand.seams.BrandPageHeaderSettingsFetcher
import com.faire.brand.seams.BrandPageMadeInCountriesFetcher
import com.faire.brand.seams.BrandPageNextOrderReturnEligibilityChecker
import com.faire.brand.seams.BrandPagePreviousOrdersChecker
import com.faire.brand.seams.BrandPageRetailerMilestonesFetcher
import com.faire.brand.seams.BrandPageShippingDetailsFactory
import com.faire.brand.seams.BrandPageShowroomBrandChecker
import com.faire.brand.seams.BrandPageUniversalTermsEligibilityChecker
import com.faire.brand.seams.BrandPageVideoViewStatsFetcher
import com.faire.core.executors.FaireExecutors
import com.faire.core.misk.inject.KAbstractModule
import com.faire.retailers.signup_incentive_overlap.FaireDirectRetailerWithFoiChecker
import com.google.inject.Provides
import jakarta.inject.Singleton
import java.util.concurrent.ExecutorService

/**
 * Binds the brand-page seam interfaces declared in `layout-migrating-brand-page`. The bindings stay out of the shared
 * module because every runtime that installs it binds the seams itself, and a second binding of the same interface
 * fails with `DuplicateBindingException`.
 */
internal object LayoutBrandPageModule : KAbstractModule() {
    override fun configure() {
        bind<LayoutBrandPageAboutProducerGraph>().to<LayoutBrandPageAboutProducerGraphImplementation>()
        bind<LayoutBrandPageExclusivityProducerGraph>().to<LayoutBrandPageExclusivityProducerGraphImplementation>()
        bind<LayoutBrandPageHeaderProducerGraph>().to<LayoutBrandPageHeaderProducerGraphImplementation>()
        bind<LayoutBrandPageHeaderWithPromoCardsProducerGraph>()
            .to<LayoutBrandPageHeaderWithPromoCardsProducerGraphImplementation>()
        bind<BrandPageShowroomBrandChecker>().to<LayoutBrandPageShowroomBrandChecker>()
        bind<BrandPagePreviousOrdersChecker>().to<LayoutBrandPagePreviousOrdersChecker>()
        bind<BrandPageBrandDescriptionFetcher>().to<LayoutBrandPageBrandDescriptionFetcher>()
        bind<BrandPageBrandVideoFetcher>().to<LayoutBrandPageBrandVideoFetcher>()
        bind<BrandPageVideoViewStatsFetcher>().to<LayoutBrandPageVideoViewStatsFetcher>()
        bind<BrandPageRetailerMilestonesFetcher>().to<LayoutBrandPageRetailerMilestonesFetcher>()
        bind<BrandPageNextOrderReturnEligibilityChecker>().to<LayoutBrandPageNextOrderReturnEligibilityChecker>()
        bind<BrandPageMadeInCountriesFetcher>().to<LayoutBrandPageMadeInCountriesFetcher>()
        bind<BrandPageShippingDetailsFactory>().to<LayoutBrandPageShippingDetailsFactory>()
        bind<BrandPageBrandSpecificCreditBalanceFetcher>().to<LayoutBrandPageBrandSpecificCreditBalanceFetcher>()
        bind<BrandPageHeaderSettingsFetcher>().to<LayoutBrandPageHeaderSettingsFetcher>()
        bind<BrandPageFaireFundedPromoDataLoader>().to<LayoutBrandPageFaireFundedPromoDataLoader>()
        bind<BrandPageUniversalTermsEligibilityChecker>().to<LayoutBrandPageUniversalTermsEligibilityChecker>()
        bind<FaireDirectRetailerWithFoiChecker>().to<LayoutBrandPageFaireDirectRetailerWithFoiStubChecker>()
    }

    @Provides
    @Singleton
    @BrandViewHeaderProducerGraphExecutor
    internal fun provideBrandViewHeaderProducerGraphExecutor(faireExecutors: FaireExecutors): ExecutorService {
        return faireExecutors.newVirtualThreadPerTaskExecutor("brand-view-header-producer-graph")
    }

    @Provides
    @Singleton
    @BrandViewHeaderWithPromoCardsProducerGraphExecutor
    internal fun provideBrandViewHeaderWithPromoCardsProducerGraphExecutor(
        faireExecutors: FaireExecutors,
    ): ExecutorService {
        return faireExecutors.newVirtualThreadPerTaskExecutor("brand-view-header-with-promo-cards-producer-graph")
    }

    @Provides
    @Singleton
    @BrandViewAboutProducerGraphExecutor
    internal fun provideBrandViewAboutProducerGraphExecutor(faireExecutors: FaireExecutors): ExecutorService {
        return faireExecutors.newVirtualThreadPerTaskExecutor("brand-view-about-producer-graph")
    }

    @Provides
    @Singleton
    @LayoutBrandPageExclusivityExecutor
    internal fun provideLayoutBrandPageExclusivityExecutor(faireExecutors: FaireExecutors): ExecutorService {
        return faireExecutors.newVirtualThreadPerTaskExecutor("layout-brand-page-exclusivity-producer-graph")
    }
}
