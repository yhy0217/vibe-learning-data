package com.faire.shipping.dtf_invoices.persistence.entities

import com.faire.core.cache.UncachedWireAdapter
import com.faire.core.cache.WireAdapter
import com.faire.core.env.TestAwsRegionModule
import com.faire.core.event.RealEventPublisherModule
import com.faire.core.event.TestEventsModule
import com.faire.core.jobqueue.TestJobPublisherModule
import com.faire.core.misk.inject.KAbstractModule
import com.faire.localization.DateFormatter
import com.faire.localization.NoopDateFormatter
import com.faire.localization.NoopStringTranslatorModule

object DtfInvoiceCostPublishingTestModule : KAbstractModule() {
    override fun configure() {
        install(TestEventsModule())
        install(RealEventPublisherModule())
        install(TestAwsRegionModule())
        install(TestJobPublisherModule())
        install(NoopStringTranslatorModule)

        bind<DateFormatter>().to<NoopDateFormatter>()
        bind<WireAdapter>().to<UncachedWireAdapter>()
    }
}
