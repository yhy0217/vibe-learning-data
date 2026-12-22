package com.faire.catalogs.pricing_parity

import com.faire.alert_banner.BrandAlertBannerEvent
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.jobs.ResolveProductUniverseProductOptionPricesJob
import com.faire.catalogs.pricing_parity.backfill.PricingParityBackfillModule
import com.faire.catalogs.pricing_parity.banners.MsrpEgregiousPricingAlertBannerHideJobHandler
import com.faire.catalogs.pricing_parity.banners.MsrpEgregiousPricingAlertBannerShowJobHandler
import com.faire.catalogs.pricing_parity.banners.jobs.MsrpEgregiousPricingAlertBannerHideJob
import com.faire.catalogs.pricing_parity.banners.jobs.MsrpEgregiousPricingAlertBannerShowJob
import com.faire.catalogs.pricing_parity.banners.task.MsrpEgregiousPricingAlertBannerReconciliationTask
import com.faire.catalogs.pricing_parity.brand_admin.endpoint.PricingParityBrandAdminActionsModule
import com.faire.catalogs.pricing_parity.brand_appeals.BrandAppealsModule
import com.faire.catalogs.pricing_parity.brand_penalty.EvaluateRepeatViolatorJobHandler
import com.faire.catalogs.pricing_parity.brand_penalty.jobs.EvaluateRepeatViolatorJob
import com.faire.catalogs.pricing_parity.brand_penalty.restore.BrandStandingRestoreModule
import com.faire.catalogs.pricing_parity.cooldown.endpoint.PricingEnforcementExemptionActionsModule
import com.faire.catalogs.pricing_parity.cooldown.task.PruneExpiredBrandPricingIssueCooldownsTask
import com.faire.catalogs.pricing_parity.downrank.PricingDownrankModule
import com.faire.catalogs.pricing_parity.email.CatalogsBrazeActionsModule
import com.faire.catalogs.pricing_parity.email.service.MsrpEmailSendTrackingService
import com.faire.catalogs.pricing_parity.email.service.RealMsrpEmailSendTrackingService
import com.faire.catalogs.pricing_parity.enforcement.EnforcementModule
import com.faire.catalogs.pricing_parity.ingestion.IngestMsrpViolationBrandBatchJobHandler
import com.faire.catalogs.pricing_parity.ingestion.events.MsrpViolationChangeEventConsumer
import com.faire.catalogs.pricing_parity.ingestion.jobs.IngestMsrpViolationBrandBatchJob
import com.faire.catalogs.pricing_parity.issue_cycle.CloseBrandPricingIssueCycleJobHandler
import com.faire.catalogs.pricing_parity.issue_cycle.RefreshBrandPricingIssueCycleJobHandler
import com.faire.catalogs.pricing_parity.issue_cycle.endpoint.PricingEnforcementDeadlineActionsModule
import com.faire.catalogs.pricing_parity.issue_cycle.endpoint.WspCycleActionsModule
import com.faire.catalogs.pricing_parity.issue_cycle.jobs.CloseBrandPricingIssueCycleJob
import com.faire.catalogs.pricing_parity.issue_cycle.jobs.RefreshBrandPricingIssueCycleJob
import com.faire.catalogs.pricing_parity.issue_cycle.task.CloseBrandPricingIssueCyclesTask
import com.faire.catalogs.pricing_parity.issue_cycle.task.RefreshBrandPricingIssueCycleTask
import com.faire.catalogs.pricing_parity.mispricing.MispricingActionsModule
import com.faire.catalogs.pricing_parity.mispricing.RejectProductUniverseProductOptionPricesJobHandler
import com.faire.catalogs.pricing_parity.mispricing.ResolveProductUniverseProductOptionPricesJobHandler
import com.faire.catalogs.pricing_parity.mispricing.jobs.RejectProductUniverseProductOptionPricesJob
import com.faire.catalogs.pricing_parity.mispricing.outreach.MispricingOutreachProductsModule
import com.faire.catalogs.pricing_parity.mispricing.outreach.task.MispricingOutreachEligibilityTask
import com.faire.catalogs.pricing_parity.mispricing.service.CatalogsPricingViolationProductDelistCriteriaChecker
import com.faire.catalogs.pricing_parity.mispricing.task.MarkStaleMispricingIssuesTask
import com.faire.catalogs.pricing_parity.msrp_appeals.MsrpAppealsModule
import com.faire.catalogs.pricing_parity.msrp_appeals.SubmitMsrpAppealJobHandler
import com.faire.catalogs.pricing_parity.msrp_appeals.jobs.SubmitMsrpAppealJob
import com.faire.catalogs.pricing_parity.msrp_review.MsrpReviewModule
import com.faire.catalogs.products.api.ProductDelistCriteriaChecker
import com.faire.core.event.BatchEventConsumerModule
import com.faire.core.event.EventPublisherModule
import com.faire.core.jobqueue.amazonsqs.AmazonSqsQueueConfig
import com.faire.core.misk.inject.KAbstractModule
import com.faire.tasks.RecoveryMethod
import com.faire.tasks.TaskConfiguration
import org.joda.time.DateTimeZone

object CatalogsPricingParityModule : KAbstractModule() {
    override fun configure() {
        install(MsrpReviewModule)
        install(MsrpAppealsModule)
        install(BrandAppealsModule)
        install(MispricingActionsModule)
        install(CatalogsBrazeActionsModule)
        install(MispricingOutreachProductsModule)
        install(EnforcementModule)
        install(PricingParityBackfillModule)
        install(PricingEnforcementExemptionActionsModule)
        install(PricingEnforcementDeadlineActionsModule)
        install(WspCycleActionsModule)
        install(BrandStandingRestoreModule)
        install(PricingParityBrandAdminActionsModule)
        install(PricingDownrankModule)

        install(BatchEventConsumerModule.create<MsrpViolationChangeEventConsumer>())

        install(
            AmazonSqsQueueConfig
                .builder<ResolveProductUniverseProductOptionPricesJob>()
                .queueName("resolve-product-universe-product-option-prices")
                .handlerClass<ResolveProductUniverseProductOptionPricesJobHandler>()
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig
                .builder<RejectProductUniverseProductOptionPricesJob>()
                .queueName("reject-product-universe-product-option-prices")
                .handlerClass<RejectProductUniverseProductOptionPricesJobHandler>()
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig
                .builder<SubmitMsrpAppealJob>()
                .queueName("submit-msrp-appeal")
                .handlerClass<SubmitMsrpAppealJobHandler>()
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig
                .builder<RefreshBrandPricingIssueCycleJob>()
                .queueName("refresh-brand-pricing-issue-cycle")
                .handlerClass<RefreshBrandPricingIssueCycleJobHandler>()
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig
                .builder<CloseBrandPricingIssueCycleJob>()
                .queueName("close-brand-pricing-issue-cycle")
                .handlerClass<CloseBrandPricingIssueCycleJobHandler>()
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig
                .builder<EvaluateRepeatViolatorJob>()
                .queueName("evaluate-repeat-violator")
                .handlerClass<EvaluateRepeatViolatorJobHandler>()
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig
                .builder<IngestMsrpViolationBrandBatchJob>()
                .queueName("ingest-msrp-violation-brand-batch")
                .defaultConsumerCount(2)
                .handlerClass<IngestMsrpViolationBrandBatchJobHandler>()
                .buildModule(),
        )

        install(EventPublisherModule.create<BrandAlertBannerEvent>())

        install(
            AmazonSqsQueueConfig
                .builder<MsrpEgregiousPricingAlertBannerShowJob>()
                .queueName("msrp-egregious-pricing-alert-banner-show")
                .handlerClass<MsrpEgregiousPricingAlertBannerShowJobHandler>()
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig
                .builder<MsrpEgregiousPricingAlertBannerHideJob>()
                .queueName("msrp-egregious-pricing-alert-banner-hide")
                .handlerClass<MsrpEgregiousPricingAlertBannerHideJobHandler>()
                .buildModule(),
        )

        install(
            TaskConfiguration
                .builder<MispricingOutreachEligibilityTask>()
                .withCronSchedule("0 9 * * *", DateTimeZone.UTC)
                .recoveryMethod(RecoveryMethod.RUN_IMMEDIATELY)
                .buildModule(),
        )
        install(
            TaskConfiguration
                .builder<MsrpEgregiousPricingAlertBannerReconciliationTask>()
                // Runs 30 minutes after MsrpEnforcementOutreachEligibilityTask so the global alert
                // banner is reconciled soon after outreach emails go out. The hour range rolls
                // forward by one since the 30-minute offset from :30 crosses into the next hour.
                .withCronSchedule("0 17-19 * * *", DateTimeZone.UTC)
                .recoveryMethod(RecoveryMethod.RUN_IMMEDIATELY)
                .buildModule(),
        )

        install(
            TaskConfiguration
                .builder<MarkStaleMispricingIssuesTask>()
                // Frequent runs so the capped per-run drain keeps up with bursty ingest.
                .withCronSchedule("0 */2 * * *", DateTimeZone.UTC)
                .buildModule(),
        )

        install(
            TaskConfiguration
                .builder<RefreshBrandPricingIssueCycleTask>()
                .manual()
                .buildModule(),
        )

        install(
            TaskConfiguration
                .builder<CloseBrandPricingIssueCyclesTask>()
                .withCronSchedule("0 6 * * *", DateTimeZone.UTC)
                .buildModule(),
        )

        install(
            TaskConfiguration
                .builder<PruneExpiredBrandPricingIssueCooldownsTask>()
                .withCronSchedule("0 * * * *", DateTimeZone.UTC)
                .buildModule(),
        )

        bind<MsrpEmailSendTrackingService>().to<RealMsrpEmailSendTrackingService>()

        bindSet<ProductDelistCriteriaChecker> {
            to<CatalogsPricingViolationProductDelistCriteriaChecker>()
        }
    }
}
