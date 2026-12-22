package com.faire.catalogs.persistence.pricing_parity

import com.faire.catalogs.persistence.pricing_parity.cooldown.entities.DbBrandPricingIssueCooldown
import com.faire.catalogs.persistence.pricing_parity.deadline_extension.entities.DbBrandPricingIssueDeadlineExtension
import com.faire.catalogs.persistence.pricing_parity.downrank.entities.DbPricingDownrankProductSignal
import com.faire.catalogs.persistence.pricing_parity.feedback.entities.DbCatalogMispricingResolutionFeedback
import com.faire.catalogs.persistence.pricing_parity.feedback.entities.DbCatalogMispricingResolutionFeedbackIssue
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.DbBrandPricingIssueCycle
import com.faire.catalogs.persistence.pricing_parity.msrp_appeal.entities.DbCatalogMsrpViolationAppeal
import com.faire.catalogs.persistence.pricing_parity.msrp_batch_run.entities.DbBrandMsrpViolationBatchRun
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.DbMsrpReviewAudit
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.DbMsrpReviewItem
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.DbMsrpReviewItemProductOption
import com.faire.catalogs.persistence.pricing_parity.price_violation.DbCatalogProductOptionPriceViolation
import com.faire.catalogs.persistence.pricing_parity.price_violation.entities.DbCatalogPricingReviewProduct
import com.faire.catalogs.persistence.pricing_parity.price_violation.entities.DbCatalogPricingViolationAudit
import com.faire.catalogs.persistence.pricing_parity.price_violation.entities.DbCatalogPricingViolationAuditAppeal
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.ProductUniverseProductOptionPriceStatusEventsModule
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.DbCatalogProductUniverseProductOptionPrice
import com.faire.common.TokenType
import com.faire.common.TokenType.PRICING_REVIEW_PRODUCT
import com.faire.common.TokenType.PRICING_VIOLATION_AUDIT
import com.faire.common.TokenType.PRICING_VIOLATION_AUDIT_APPEAL
import com.faire.core.event.BatchEventConsumerModule
import com.faire.core.event.BatchReplicatedExposedEntityEventConsumer
import com.faire.persistence.DbEntity
import com.faire.persistence.inject.AbstractEntitiesModule
import com.faire.products.PricingReviewProductEvent
import com.faire.products.PricingViolationAuditAppealEvent
import com.faire.products.PricingViolationAuditEvent
import kotlin.reflect.KClass

object CatalogsPricingParityPersistenceModule : AbstractEntitiesModule() {
    override val entities: Set<KClass<out DbEntity>> = setOf(
        DbBrandMsrpViolationBatchRun::class,
        DbBrandPricingIssueCooldown::class,
        DbBrandPricingIssueCycle::class,
        DbBrandPricingIssueDeadlineExtension::class,
        DbPricingDownrankProductSignal::class,
        DbCatalogProductOptionPriceViolation::class,
        DbCatalogPricingViolationAudit::class,
        DbCatalogPricingViolationAuditAppeal::class,
        DbCatalogPricingReviewProduct::class,
        DbCatalogMispricingResolutionFeedback::class,
        DbCatalogMispricingResolutionFeedbackIssue::class,
        DbMsrpReviewAudit::class,
        DbCatalogMsrpViolationAppeal::class,
        DbMsrpReviewItem::class,
        DbMsrpReviewItemProductOption::class,
        DbCatalogProductUniverseProductOptionPrice::class,
    )

    override val entityTokenTypes: Map<TokenType, KClass<out DbEntity>> = mapOf(
        TokenType.PRICING_VIOLATION_AUDIT to DbCatalogPricingViolationAudit::class,
        TokenType.PRICING_VIOLATION_AUDIT_APPEAL to DbCatalogPricingViolationAuditAppeal::class,
        TokenType.PRICING_REVIEW_PRODUCT to DbCatalogPricingReviewProduct::class,
    )

    override fun configureOther() {
        install(ProductUniverseProductOptionPriceStatusEventsModule)
        install(
            BatchEventConsumerModule.create<
                BatchReplicatedExposedEntityEventConsumer<
                    DbCatalogPricingViolationAudit,
                    PricingViolationAuditEvent,
                    PRICING_VIOLATION_AUDIT,
                    >,
                >(),
        )
        install(
            BatchEventConsumerModule.create<
                BatchReplicatedExposedEntityEventConsumer<
                    DbCatalogPricingViolationAuditAppeal,
                    PricingViolationAuditAppealEvent,
                    PRICING_VIOLATION_AUDIT_APPEAL,
                    >,
                >(),
        )
        install(
            BatchEventConsumerModule.create<
                BatchReplicatedExposedEntityEventConsumer<
                    DbCatalogPricingReviewProduct,
                    PricingReviewProductEvent,
                    PRICING_REVIEW_PRODUCT,
                    >,
                >(),
        )
    }
}
