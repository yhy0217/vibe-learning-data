package com.faire.misk

import com.faire.core.lifecycle.InitializingServiceModule
import com.faire.core.misk.inject.InstallOnceModule
import com.faire.core.misk.inject.KAbstractModule
import com.faire.events.EventAuditKinesisRecorder
import com.faire.events.EventRecordKinesisRecorderModule
import com.faire.vendor.amazon.KinesisFirehoseClient
import com.faire.vendor.amazon.RealAmazonKinesisFirehoseModule
import com.faire.vendor.amazon.RealKinesisFirehoseClient
import misk.ApplicationInterceptor

/**
 * A module that configures the system to record kinesis events with
 * [KinesisEventRecordingInterceptor]. This interceptor allows the endpoint
 * URLs exposed by the application to be exported quickly for the DS team to
 * later process.
 *
 * By default this module will automatically start listening to endpoints, in
 * addition to setting up the required modules to publish them. If services
 * will be manually publishing these events they can set
 * [includeEventInterceptor] to `false` to skip adding the interceptor.
 */
class KinesisFirehosePublishingModule(
    private val includeEventInterceptor: Boolean = true,
) : InstallOnceModule() {
    override fun configure() {
        bind<KinesisFirehoseClient>().to<RealKinesisFirehoseClient>()

        install(RealAmazonKinesisFirehoseModule())

        install(EventRecordKinesisRecorderModule)
        install(InitializingServiceModule<EventAuditKinesisRecorder>())
        install(InitializingServiceModule<RealKinesisFirehoseClient>())

        if (includeEventInterceptor) {
            install(object : KAbstractModule() {
                override fun configure() {
                    multibind<ApplicationInterceptor.Factory>().to<KinesisEventRecordingInterceptor.Factory>()
                }
            })
        }
    }
}
