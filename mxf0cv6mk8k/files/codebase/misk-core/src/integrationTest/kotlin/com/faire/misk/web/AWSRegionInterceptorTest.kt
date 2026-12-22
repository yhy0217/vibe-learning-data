package com.faire.misk.web

import com.faire.core.env.ConfigVars
import com.faire.core.env.CoreConfigKey
import com.faire.core.env.TestAwsRegionModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.misk.TestEndpointInvoker
import com.faire.misk.TestMiskCoreModule
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.security.authz.Unauthenticated
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import misk.web.Get
import misk.web.NetworkInterceptor
import misk.web.WebActionModule
import misk.web.actions.WebAction
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.WEBSERVER)
internal class AWSRegionInterceptorTest {
    @MiskTestModule
    private val module = TestModule()

    @Inject
    private lateinit var configVars: ConfigVars

    @Inject
    private lateinit var endpointInvoker: TestEndpointInvoker

    @Test
    fun `intercept - should intercept and add the X-FAIRE-REGION response header (us-east-1 default)`() {
        val response = endpointInvoker.invoke("/call/test")

        assertThat(response.code).isEqualTo(200)
        assertThat(response.headers[AWSRegionInterceptor.X_FAIRE_REGION_HEADER])
            .isEqualTo("us-east-1")
    }

    @Test
    fun `intercept - given a valid endpoint call, should intercept and add the X-FAIRE-REGION (not default)`() {
        configVars.overrideConfigValue(CoreConfigKey.AWS_REGION, "eu-central-1")
        val response = endpointInvoker.invoke("/call/test")

        assertThat(response.code).isEqualTo(200)
        assertThat(response.headers[AWSRegionInterceptor.X_FAIRE_REGION_HEADER])
            .isEqualTo("eu-central-1")
    }

    private class TestModule : KAbstractModule() {
        override fun configure() {
            install(TestMiskCoreModule())
            install(TestAwsRegionModule())
            multibind<NetworkInterceptor.Factory>().to<AWSRegionInterceptor.Factory>()
            install(WebActionModule.create<TestRestAction>())
        }

        @Singleton
        @TagProductArea(ProductArea.TEST)
        class TestRestAction @Inject constructor() : WebAction {
            @Get("/call/test")
            @Unauthenticated
            fun call(): String = "Hello, world"
        }
    }
}
