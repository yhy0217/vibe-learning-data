package com.faire.misk.logging

import com.faire.api.ApiException
import com.faire.core.env.ServiceName
import com.faire.core.http.httpHeadersOf
import com.faire.core.logging.LogResponse
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.TestSessionDataProvider
import com.faire.core.session.ThreadLocalTestSessionDataProvider
import com.faire.events.Latency
import com.faire.events.LatencyKinesisRecorder
import com.faire.events.LatencyMetricSetting
import com.faire.misk.TestEndpointInvoker
import com.faire.misk.TestMiskCoreModule
import com.faire.misk.web.exception.MiskApiExceptionMapper
import com.faire.proto.data.BasicUser
import com.faire.proto.data.UserRole
import com.faire.settings.SettingsMutator
import com.faire.vendor.amazon.FakeKinesisFirehoseClient
import com.faire.vendor.amazon.KinesisFirehoseClient
import com.faire.vendor.amazon.dynamodb.FakeAmazonDynamoDbModule
import com.google.inject.util.Modules
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.Action
import misk.security.authz.Unauthenticated
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import misk.web.Get
import misk.web.NetworkChain
import misk.web.NetworkInterceptor
import misk.web.WebActionModule
import misk.web.actions.WebAction
import misk.web.exceptions.ExceptionMapperModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import com.faire.events.proto.Latency as LatencyProto

@MiskTest(startService = true)
@TagProductArea(ProductArea.WEBSERVER)
internal class RequestLatencyRecordingInterceptorTest {
    @MiskTestModule
    private val module = TestModule()

    @Inject
    private lateinit var endpointInvoker: TestEndpointInvoker

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var kinesisFirehoseClient: FakeKinesisFirehoseClient

    @Inject
    private lateinit var latencyRecorder: LatencyKinesisRecorder

    private val headers = httpHeadersOf("User-Agent" to "test_agent", "X-Request-ID" to "test_request")

    @Test
    fun `response latency is sent to kinesis`() {
        settingsMutator.writeSingleValue(
            LatencyMetricSetting.ENABLE_ENDPOINT_LATENCY_METRICS_FOR_SERVICE,
            setOf(ServiceName("misk-service")),
        )
        kinesisFirehoseClient.reset()

        endpointInvoker.invoke(path = BAD_REQUEST_PATH, headers = headers)
        latencyRecorder.flush()
        val latencyRecord = kinesisFirehoseClient.getLastRecord(KinesisFirehoseClient.LATENCY) as Latency
        assertThat(latencyRecord.latencyInMs).isNotNull()
        assertThat(latencyRecord.requestUrl).isEqualTo(BAD_REQUEST_PATH)
        assertThat(latencyRecord.returnStatus).isEqualTo(400.toString())
        assertThat(latencyRecord.metricType).isEqualTo(LatencyProto.LatencyMetricType.ENDPOINT)
        assertThat(latencyRecord.httpMethod).isEqualTo("GET")
        assertThat(latencyRecord.brandToken).isEqualTo("brand")
        assertThat(latencyRecord.retailerToken).isEqualTo("retailer")
        assertThat(latencyRecord.userToken).isEqualTo("user")
        assertThat(latencyRecord.language).isNotNull()
        assertThat(latencyRecord.serviceName).isEqualTo("misk-service")
        assertThat(latencyRecord.requestId).isEqualTo("test_request")
        kinesisFirehoseClient.reset()
    }

    @Test
    fun `response latency ignored for _liveness and _readiness requests`() {
        settingsMutator.writeSingleValue(
            LatencyMetricSetting.ENABLE_ENDPOINT_LATENCY_METRICS_FOR_SERVICE,
            setOf(ServiceName("misk-service")),
        )
        kinesisFirehoseClient.reset()

        endpointInvoker.invoke(path = "/_liveness", headers = headers)
        endpointInvoker.invoke(path = "/_readiness", headers = headers)
        latencyRecorder.flush()
        val records = kinesisFirehoseClient.count(KinesisFirehoseClient.LATENCY)
        assertThat(records).isEqualTo(0)
    }

    @Singleton
    @TagProductArea(ProductArea.TEST)
    internal class TestAction @Inject constructor() : WebAction {
        @Get(BAD_REQUEST_PATH)
        @Unauthenticated
        @LogResponse
        fun throwBadRequest(): String {
            throw ApiException.badRequest("This endpoints always throws a bad request")
        }
    }

    private class TestModule : KAbstractModule() {
        override fun configure() {
            install(
                Modules.override(TestMiskCoreModule()).with(
                    object : KAbstractModule() {
                        override fun configure() {
                            bind<SessionDataProvider>().to<ThreadLocalTestSessionDataProvider>()
                            bind<TestSessionDataProvider>().to<ThreadLocalTestSessionDataProvider>()
                        }
                    },
                ),
            )
            install(WebActionModule.create<TestAction>())
            install(ExceptionMapperModule.create<ApiException, MiskApiExceptionMapper>())
            install(FakeAmazonDynamoDbModule())
            bind<ServiceName>().toInstance(ServiceName("misk-service"))
            multibind<NetworkInterceptor.Factory>().to<SessionSetterInterceptor.Factory>()
            multibind<NetworkInterceptor.Factory>().to<RequestLatencyRecordingInterceptor.Factory>()
        }

        @Singleton
        class SessionSetterInterceptor @Inject constructor(
            private val sessionDataProvider: TestSessionDataProvider,
        ) : NetworkInterceptor {
            private val requestUser: BasicUser? = defaultUser
            override fun intercept(chain: NetworkChain) {
                val user = requestUser
                if (user != null) {
                    sessionDataProvider.set(user)
                }
                chain.proceed(chain.httpCall)
            }

            @Singleton
            class Factory @Inject constructor(
                private val sessionDataProvider: TestSessionDataProvider,
            ) : NetworkInterceptor.Factory {
                override fun create(action: Action): SessionSetterInterceptor {
                    return SessionSetterInterceptor(sessionDataProvider)
                }
            }
        }
    }
}

private const val BAD_REQUEST_PATH = "/bad-request-exception"
private val defaultUser: BasicUser = BasicUser(
    roles = listOf(UserRole.MAKER, UserRole.RETAILER),
    brandToken = "brand",
    retailerToken = "retailer",
    token = "user",
)
