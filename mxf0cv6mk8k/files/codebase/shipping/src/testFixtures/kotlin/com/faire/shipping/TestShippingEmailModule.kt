package com.faire.shipping

import com.faire.common.test.ResettableFake
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.vendor.amazon.s3.TestAmazonS3Module
import com.faire.email.EmailUnsubscriber
import com.faire.email.OutgoingEmailSender
import com.faire.email.RealEmailUnsubscriber
import com.faire.email.TestEmailSenderClient
import com.faire.email.TestEmailSenderSharedModule
import com.faire.email.TestOutgoingEmailService
import com.faire.email.client.FakeInternalOutgoingEmailServiceApi
import com.faire.email.client.InternalOutgoingEmailServiceApi
import com.faire.email.client.OutgoingEmailClient
import com.faire.email.client.RealRemoteOutgoingEmailSenderService
import com.faire.email.client.RealRemoteOutgoingEmailService
import com.faire.email.client.RemoteOutgoingEmailSenderService
import com.faire.email.client.RemoteOutgoingEmailService
import com.faire.email.client.TestOutgoingEmailSuppressionClientModule
import com.faire.email.unsubscriber.EmailUnsubscriberService
import com.faire.email.unsubscriber.TestEmailUnsubscriberService
import com.faire.emailsender.EmailServiceProvidersModule
import com.faire.emailsender.proto.EmailSenderClient
import com.faire.stateful_fake.StatefulFakeModule
import com.faire.vendor.braze.BrazeFakeModule
import com.faire.vendor.postmark.PostmarkFakeModule
import jakarta.inject.Inject

private class TestOutgoingEmailServiceResettableAdapter @Inject constructor(
    private val service: TestOutgoingEmailService,
) : ResettableFake {
    override fun reset() {
        service.sendError = null
        service.outgoingEmails.clear()
        service.sentEmails.clear()
    }
}

private class TestEmailSenderClientResettableAdapter @Inject constructor(
    private val client: TestEmailSenderClient,
) : ResettableFake {
    override fun reset() = client.reset()
}

private class TestEmailUnsubscriberServiceResettableAdapter @Inject constructor(
    private val service: TestEmailUnsubscriberService,
) : ResettableFake {
    override fun reset() = service.reset()
}

internal object TestShippingEmailModule : KAbstractModule() {
    override fun configure() {
        bind<EmailSenderClient>().to<TestEmailSenderClient>()
        bind<EmailUnsubscriber>().to<RealEmailUnsubscriber>()
        bind<EmailUnsubscriberService>().to<TestEmailUnsubscriberService>()
        bind<InternalOutgoingEmailServiceApi>().to<FakeInternalOutgoingEmailServiceApi>()
        bindSet<ResettableFake> { to<FakeInternalOutgoingEmailServiceApi>() }
        bindSet<ResettableFake> { to<TestOutgoingEmailServiceResettableAdapter>() }
        bindSet<ResettableFake> { to<TestEmailSenderClientResettableAdapter>() }
        bindSet<ResettableFake> { to<TestEmailUnsubscriberServiceResettableAdapter>() }
        bind<OutgoingEmailSender>().to<OutgoingEmailClient>()
        bind<RemoteOutgoingEmailService>().to<RealRemoteOutgoingEmailService>()
        bind<RemoteOutgoingEmailSenderService>().to<RealRemoteOutgoingEmailSenderService>()

        install(BrazeFakeModule)
        install(EmailServiceProvidersModule)
        install(PostmarkFakeModule)
        install(TestAmazonS3Module)
        install(TestEmailSenderSharedModule)
        install(TestOutgoingEmailSuppressionClientModule)

        install(
            object : StatefulFakeModule() {
                override fun configure() {
                    bindFake<TestOutgoingEmailService>()
                }
            },
        )
    }
}
