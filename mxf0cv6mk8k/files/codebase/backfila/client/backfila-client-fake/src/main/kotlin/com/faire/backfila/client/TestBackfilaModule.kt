package com.faire.backfila.client

import app.cash.backfila.client.BackfilaManagementClient
import com.faire.core.misk.inject.KAbstractModule
import com.faire.vendor.amazon.dynamodb.FaireDynamoDBClient
import com.faire.vendor.amazon.dynamodb.FakeFaireDynamoDBClient
import com.faire.vendor.datadog.DatadogApi
import com.faire.vendor.datadog.FakeDatadogApi
import com.google.inject.Module
import com.google.inject.Provides
import com.google.inject.util.Modules
import jakarta.inject.Singleton

object TestBackfilaModule : Module by Modules.override(BackfilaModule(installLifecycle = true))
    .with(object : KAbstractModule() {
        override fun configure() {
            bind(BackfilaManagementClient::class.java).to(FakeBackfilaManagementClient::class.java)
        }

        @Provides
        @Singleton
        @ForDatabaseThrottler
        fun provideThrottleStateDynamoClient(): FaireDynamoDBClient = FakeFaireDynamoDBClient()

        @Provides
        @ForDatabaseThrottler
        fun provideThrottlerDatadogApi(fakeDatadogApi: FakeDatadogApi): DatadogApi = fakeDatadogApi
    })
