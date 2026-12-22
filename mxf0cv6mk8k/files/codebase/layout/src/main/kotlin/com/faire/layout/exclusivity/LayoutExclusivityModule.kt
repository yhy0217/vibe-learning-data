package com.faire.layout.exclusivity

import com.faire.core.executors.FaireExecutors
import com.faire.core.misk.inject.KAbstractModule
import com.faire.exclusivity.BrandExclusivityAgreementDataLoader
import com.faire.exclusivity.CoreRadiusCalculator
import com.faire.exclusivity.ExclusivityAreaBlockCalculator
import com.faire.exclusivity.ExclusivityDataLoader
import com.faire.exclusivity_access.ExclusivityAccessDataLoader
import com.faire.exclusivity_access.ExclusivityAccessService
import com.faire.exclusivity_access.RealExclusivityAccessService
import com.faire.exclusivity_agreement.ExclusivityAgreementUtils
import com.faire.exclusivity_agreement.RealExclusivityAgreementUtils
import com.faire.exclusivity_agreement.RetailerCreditRiskDataLoader
import com.faire.exclusivity_promo.ExclusivityPromoDataLoader
import com.faire.exclusivity_promo.ExclusivityPromoLabelRenderer
import com.faire.exclusivity_promo.RealExclusivityPromoLabelRenderer
import com.faire.product_detail_page.producers.ExclusivityAgreementStateExecutor
import com.faire.product_detail_page.producers.ExclusivityAgreementStateProducerGraph
import com.faire.product_detail_page.producers.ExclusivityAgreementStateProducerGraphImplementation
import com.faire.retailers.ExclusivityZoneInformationQueries
import com.faire.retailers.RadiusCalculator
import com.google.inject.Provides
import jakarta.inject.Singleton
import java.util.concurrent.ExecutorService

internal class LayoutExclusivityModule : KAbstractModule() {
    override fun configure() {
        bind<ExclusivityDataLoader>().to<LayoutExclusivityDataLoader>()
        bind<BrandExclusivityAgreementDataLoader>().to<LayoutExclusivityDataLoader>()
        bind<ExclusivityAccessDataLoader>().to<LayoutExclusivityDataLoader>()
        bind<ExclusivityPromoDataLoader>().to<LayoutExclusivityDataLoader>()
        bind<RetailerCreditRiskDataLoader>().to<LayoutExclusivityDataLoader>()
        bind<ExclusivityAccessService>().to<RealExclusivityAccessService>()
        bind<ExclusivityAgreementUtils>().to<RealExclusivityAgreementUtils>()
        bind<ExclusivityPromoLabelRenderer>().to<RealExclusivityPromoLabelRenderer>()
        bind<RadiusCalculator>().to<CoreRadiusCalculator>()
        bind<ExclusivityAreaBlockCalculator>().to<CoreRadiusCalculator>()
        bind<ExclusivityZoneInformationQueries>().toInstance(LayoutExclusivityZoneInformationQueries)
        bind<ExclusivityAgreementStateProducerGraph>().to<ExclusivityAgreementStateProducerGraphImplementation>()
    }

    @Provides
    @Singleton
    @ExclusivityAgreementStateExecutor
    fun provideExclusivityAgreementStateExecutor(faireExecutors: FaireExecutors): ExecutorService {
        return faireExecutors.newVirtualThreadPerTaskExecutor("layout-exclusivity-agreement-state-producer")
    }
}
