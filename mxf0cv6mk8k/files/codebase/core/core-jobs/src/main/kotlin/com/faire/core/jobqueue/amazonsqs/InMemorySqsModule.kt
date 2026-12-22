package com.faire.core.jobqueue.amazonsqs

import com.faire.core.misk.inject.KAbstractModule
import software.amazon.awssdk.services.sqs.SqsAsyncClient
import software.amazon.awssdk.services.sqs.SqsClient

object InMemorySqsModule : KAbstractModule() {
    override fun configure() {
        bind<SqsClient>().to<InMemoryAmazonSqs>()
        bind<AmazonSqsMessageDeleter>().to<InMemoryAmazonSqsMessageDeleter>()
        optionalBinder<SqsAsyncClient>()
    }
}
