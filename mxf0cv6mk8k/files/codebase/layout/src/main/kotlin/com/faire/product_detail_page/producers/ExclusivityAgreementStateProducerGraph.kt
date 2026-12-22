package com.faire.product_detail_page.producers

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.CurrentUser
import com.faire.core.session.NullableActionScopedCurrencyUnitProducer
import com.faire.core.session.SessionDataProducer
import com.faire.core.session.SessionDataRetailerTokenProducer
import com.faire.producers.api.Dependency
import com.faire.producers.api.Producer
import com.faire.producers.api.ProducerGraph
import com.faire.producers.api.ProducerGraphExecutorQualifier
import com.faire.producers.api.Produces
import com.faire.product_detail_page.producers.qualifiers.ActiveExclusivityAgreement
import com.faire.product_detail_page.producers.qualifiers.ActiveExclusivityAgreementRequest
import com.faire.product_detail_page.producers.qualifiers.BlockedByExclusivityAgreementsInArea
import com.faire.product_detail_page.producers.qualifiers.BrandActiveState
import com.faire.product_detail_page.producers.qualifiers.BrandRestrictedByAgreementsWithinPaymentPeriod
import com.faire.product_detail_page.producers.qualifiers.BrandRestrictedByExclusivityCreditBalance
import com.faire.product_detail_page.producers.qualifiers.BrandRestrictedForRetailer
import com.faire.product_detail_page.producers.qualifiers.BrandRestrictedForRetailerZipcode
import com.faire.product_detail_page.producers.qualifiers.RetailerHasCanceledExclusivityAgreements
import com.faire.product_detail_page.producers.qualifiers.RetailerHasCompletedPaymentForBrandOrder
import com.faire.product_detail_page.producers.qualifiers.SkipExclusivityComputation
import com.faire.product_detail_page.producers.qualifiers.UnsettledExclusivityAgreement
import com.faire.proto.exclusivity_agreement.client.ExclusivityAvailabilityState.State
import jakarta.inject.Qualifier

@ProducerGraph
@TagProductArea(ProductArea.EXCLUSIVITY)
@ExclusivityAgreementStateExecutor
@Dependency(
    BrandRestrictedByAgreementsWithinPaymentPeriodBatchProducer::class,
    BrandRestrictedByAgreementsWithinPaymentPeriod::class,
)
@Dependency(
    BrandRestrictedByExclusivityCreditBalanceBatchProducer::class,
    BrandRestrictedByExclusivityCreditBalance::class,
)
@Dependency(
    RetailerHasCanceledExclusivityAgreementsProducer::class,
    RetailerHasCanceledExclusivityAgreements::class,
)
@Dependency(
    RetailerHasCompletedPaymentForBrandOrderProducer::class,
    RetailerHasCompletedPaymentForBrandOrder::class,
)
@Dependency(ActiveExclusivityAgreementBatchProducer::class, ActiveExclusivityAgreement::class)
@Dependency(ActiveExclusivityAgreementRequestBatchProducer::class, ActiveExclusivityAgreementRequest::class)
@Dependency(BlockedByExclusivityAgreementsInAreaBatchProducer::class, BlockedByExclusivityAgreementsInArea::class)
@Dependency(BrandActiveStateBatchProducer::class, BrandActiveState::class)
@Dependency(BrandExclusivityMinimumBatchProducer::class)
@Dependency(BrandRestrictedForRetailerProducer::class, BrandRestrictedForRetailer::class)
@Dependency(BrandRestrictedForRetailerZipcodeBatchProducer::class, BrandRestrictedForRetailerZipcode::class)
@Dependency(BrandTokenToListProducer::class)
@Dependency(ExclusivityAgreementStateBatchProducer::class)
@Dependency(ExclusivityBlockedBrandsProducer::class)
@Dependency(ExclusivityLocationProducer::class)
@Dependency(FaireExclusivityZoneDataProducer::class)
@Dependency(LayoutRetailerToRetailerProducer::class)
@Dependency(NeighboursEncodedIndexesProducer::class)
@Dependency(NullableActionScopedCurrencyUnitProducer::class, CurrentUser::class)
@Dependency(RetailerProducer::class)
@Dependency(SessionDataProducer::class)
@Dependency(SessionDataRetailerTokenProducer::class)
@Dependency(ShouldSkipExclusivityComputationsProducer::class, SkipExclusivityComputation::class)
@Dependency(SingleBrandTokenToSetProducer::class)
@Dependency(UnsettledExclusivityAgreementProducer::class, UnsettledExclusivityAgreement::class)
internal interface ExclusivityAgreementStateProducerGraph : Producer {
    @Produces
    fun produces(brandToken: Token<BRAND>): Map<Token<BRAND>, State>
}

@Qualifier
@ProducerGraphExecutorQualifier
@Retention(AnnotationRetention.RUNTIME)
@Target(AnnotationTarget.FUNCTION, AnnotationTarget.CLASS, AnnotationTarget.VALUE_PARAMETER)
internal annotation class ExclusivityAgreementStateExecutor
