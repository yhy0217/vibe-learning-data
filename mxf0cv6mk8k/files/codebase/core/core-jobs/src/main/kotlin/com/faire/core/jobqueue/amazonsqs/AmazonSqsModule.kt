package com.faire.core.jobqueue.amazonsqs

import com.faire.core.encode.Decoder
import com.faire.core.encode.Gzip
import com.faire.core.encode.LZ4
import com.faire.core.env.AwsRegion
import com.faire.core.env.ConfigVars
import com.faire.core.env.CoreConfigKey
import com.faire.core.jobqueue.DlxJobManager
import com.faire.core.jobqueue.SeedMapFilter
import com.faire.core.misk.inject.KAbstractModule
import com.faire.settings.SettingsMementoModule
import com.faire.vendor.amazon.defaults.AwsSdkClientDefaults
import com.google.inject.Provider
import com.google.inject.Provides
import jakarta.inject.Singleton
import software.amazon.awssdk.http.apache.ApacheHttpClient
import software.amazon.awssdk.http.nio.netty.NettyNioAsyncHttpClient
import software.amazon.awssdk.regions.Region
import software.amazon.awssdk.services.sqs.SqsAsyncClient
import software.amazon.awssdk.services.sqs.SqsClient

/** Common dependencies to either consume from or publish to Amazon SQS. */
object AmazonSqsModule : KAbstractModule() {
    override fun configure() {
        install(JobQueueEmptyMapBindingsModule)
        bind<DlxJobManager>().to<AmazonSqsDlxJobManager>()
        bind<AmazonSqsMessageDeleter>().to<AmazonSqsBatchMessageDeleter>()
        optionalBinder<SqsAsyncClient>()

        bindSet<SeedMapFilter> { }
        install(SettingsMementoModule)

        // Known decoders (Content-Encoding -> decoder). Consumers only need to decode.
        newMapBinder<String, Decoder>().apply {
            addBinding(Gzip.contentEncoding).toInstance(Gzip)
            addBinding(LZ4.contentEncoding).toInstance(LZ4)
        }
    }

    @Provides
    @Singleton
    internal fun provideAmazonSqsClient(
        configVars: ConfigVars,
        awsRegionProvider: Provider<AwsRegion>,
    ): SqsClient {
        return AwsSdkClientDefaults.applyLegacyRetryDefault(
            SqsClient.builder()
                .region(Region.of(awsRegionProvider.get().region))
                // Prefer using builder so the SDK can manage the lifecycle of the client.
                .httpClientBuilder(
                    ApacheHttpClient.builder()
                        .maxConnections(configVars.getInt(CoreConfigKey.LEASES_MAXIMUM_POD_LIMIT)),
                ),
        ).build()
    }

    @Provides
    @Singleton
    internal fun provideAmazonSqsAsyncClient(
        configVars: ConfigVars,
        awsRegionProvider: Provider<AwsRegion>,
    ): SqsAsyncClient {
        return AwsSdkClientDefaults.applyLegacyRetryDefault(
            SqsAsyncClient.builder()
                .region(Region.of(awsRegionProvider.get().region))
                // Prefer using builder so the SDK can manage the lifecycle of the client.
                .httpClientBuilder(
                    NettyNioAsyncHttpClient.builder()
                        .maxConcurrency(configVars.getInt(CoreConfigKey.LEASES_MAXIMUM_POD_LIMIT)),
                ),
        ).build()
    }
}
