package com.faire.catalogs.pricing_parity.email

import com.faire.catalogs.pricing_parity.email.service.CatalogsBrazeRecipientResolver
import com.faire.catalogs.pricing_parity.enforcement.service.MsrpEnforcementAppealAcceptedBrazeEventSender
import com.faire.catalogs.pricing_parity.enforcement.service.MsrpEnforcementAppealAcceptedEventParameters
import com.faire.catalogs.pricing_parity.enforcement.service.MsrpEnforcementAppealRejectedBrazeEventSender
import com.faire.catalogs.pricing_parity.enforcement.service.MsrpEnforcementAppealRejectedEventParameters
import com.faire.catalogs.pricing_parity.enforcement.service.MsrpEnforcementOutreachBrazeEventSender
import com.faire.catalogs.pricing_parity.enforcement.service.MsrpEnforcementOutreachEventParameters
import com.faire.catalogs.pricing_parity.enforcement.service.MsrpEnforcementProductsDownrankedBrazeEventSender
import com.faire.catalogs.pricing_parity.enforcement.service.MsrpEnforcementProductsDownrankedEventParameters
import com.faire.catalogs.pricing_parity.enforcement.service.MsrpEnforcementRecurringReminderBrazeEventSender
import com.faire.catalogs.pricing_parity.enforcement.service.MsrpEnforcementRecurringReminderEventParameters
import com.faire.catalogs.pricing_parity.enforcement.service.MsrpEnforcementReminderFirstBrazeEventSender
import com.faire.catalogs.pricing_parity.enforcement.service.MsrpEnforcementReminderFirstEventParameters
import com.faire.catalogs.pricing_parity.mispricing.outreach.service.MsrpMispricingResolutionOutreachBrazeEventSender
import com.faire.catalogs.pricing_parity.mispricing.outreach.service.MsrpMispricingResolutionOutreachEventParameters
import com.faire.comms_planner.braze.eventsender.BrazeEventConfiguration
import com.faire.comms_planner.braze.eventsender.BrazeEventSenderModule
import com.faire.comms_planner.braze.eventsender.BrazeEventService
import com.faire.comms_planner.braze.eventsender.BrazeRecipientResolver
import com.faire.core.misk.inject.KAbstractModule
import com.faire.vendor.braze.BrazeEventName
import jakarta.inject.Singleton

/**
 * Registers [BrazeEventSender] bindings for catalogs. Installs [BrazeEventSenderModule] so the
 * `CompileAndSendToBrazeJob` SQS queue config is present in the publisher map — without it,
 * [BrazeEventSender.compileAndSendForBrand] throws `NoSuchElementException` when [JobPublisher]
 * looks up the queue. The queue and its [CompileAndSendToBrazeJobHandler] are owned per-service
 * (SQS names are prefixed with `serviceName_env_`), so catalogs publishes to and consumes its own
 * copy. Binds [BrazeRecipientResolver] for brand resolution from replicated catalogs data.
 */
internal object CatalogsBrazeEventSenderRegistryModule : KAbstractModule() {
    override fun configure() {
        install(BrazeEventSenderModule())
        bind<BrazeEventService>().inScope<Singleton>()
        bind<BrazeRecipientResolver>().to<CatalogsBrazeRecipientResolver>().inScope<Singleton>()

        install(
            BrazeEventConfiguration
                .builder<MsrpMispricingResolutionOutreachEventParameters>()
                .eventName(BrazeEventName.MSRP_MISPRICING_RESOLUTION_OUTREACH)
                .senderClass<MsrpMispricingResolutionOutreachBrazeEventSender>()
                .buildModule(),
        )

        install(
            BrazeEventConfiguration
                .builder<MsrpEnforcementOutreachEventParameters>()
                .eventName(BrazeEventName.MSRP_ENFORCEMENT_OUTREACH)
                .senderClass<MsrpEnforcementOutreachBrazeEventSender>()
                .buildModule(),
        )

        install(
            BrazeEventConfiguration
                .builder<MsrpEnforcementReminderFirstEventParameters>()
                .eventName(BrazeEventName.MSRP_ENFORCEMENT_REMINDER_FIRST)
                .senderClass<MsrpEnforcementReminderFirstBrazeEventSender>()
                .buildModule(),
        )

        install(
            BrazeEventConfiguration
                .builder<MsrpEnforcementProductsDownrankedEventParameters>()
                .eventName(BrazeEventName.MSRP_ENFORCEMENT_PRODUCTS_DOWNRANKED)
                .senderClass<MsrpEnforcementProductsDownrankedBrazeEventSender>()
                .buildModule(),
        )

        install(
            BrazeEventConfiguration
                .builder<MsrpEnforcementRecurringReminderEventParameters>()
                .eventName(BrazeEventName.MSRP_ENFORCEMENT_RECURRING_REMINDER)
                .senderClass<MsrpEnforcementRecurringReminderBrazeEventSender>()
                .buildModule(),
        )

        install(
            BrazeEventConfiguration
                .builder<MsrpEnforcementAppealRejectedEventParameters>()
                .eventName(BrazeEventName.MSRP_ENFORCEMENT_APPEAL_REJECTED)
                .senderClass<MsrpEnforcementAppealRejectedBrazeEventSender>()
                .buildModule(),
        )

        install(
            BrazeEventConfiguration
                .builder<MsrpEnforcementAppealAcceptedEventParameters>()
                .eventName(BrazeEventName.MSRP_ENFORCEMENT_APPEAL_ACCEPTED)
                .senderClass<MsrpEnforcementAppealAcceptedBrazeEventSender>()
                .buildModule(),
        )
    }
}
