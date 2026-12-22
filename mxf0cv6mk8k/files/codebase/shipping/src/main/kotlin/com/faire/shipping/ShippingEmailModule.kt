package com.faire.shipping

import com.faire.core.misk.inject.KAbstractModule
import com.faire.email.EmailUnsubscriber
import com.faire.email.RealEmailUnsubscriber
import com.faire.email.client.BackendOutgoingEmailApiModule
import com.faire.email.client.EmailSenderClientModule
import com.faire.email.client.OutgoingEmailSuppressionClientModule
import com.faire.email.client.RealRemoteOutgoingEmailService
import com.faire.email.client.RemoteOutgoingEmailService
import com.faire.email.unsubscriber.EmailUnsubscriberService
import com.faire.email.unsubscriber.RealEmailUnsubscriberService
import com.faire.vendor.braze.BrazeModule

internal class ShippingEmailModule(private val config: ShippingAppConfig) : KAbstractModule() {
    override fun configure() {
        bind<EmailUnsubscriber>().to<RealEmailUnsubscriber>()
        bind<EmailUnsubscriberService>().to<RealEmailUnsubscriberService>()
        bind<RemoteOutgoingEmailService>().to<RealRemoteOutgoingEmailService>()

        install(EmailSenderClientModule)
        install(OutgoingEmailSuppressionClientModule)
        install(BackendOutgoingEmailApiModule(config = config.faire_api))
        install(BrazeModule)
    }
}
