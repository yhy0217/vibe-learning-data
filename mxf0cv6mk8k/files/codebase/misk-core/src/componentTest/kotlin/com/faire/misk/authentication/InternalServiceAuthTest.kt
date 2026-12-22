package com.faire.misk.authentication

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.misk.TestEndpointInvoker
import com.faire.misk.TestMiskCoreModule
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import misk.web.Get
import misk.web.WebActionModule
import misk.web.actions.WebAction
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.WEBSERVER)
internal class InternalServiceAuthTest {
    @MiskTestModule
    private val module = TestModule()

    @Inject
    private lateinit var endpointInvoker: TestEndpointInvoker

    @Test
    fun `permission denied by default`() {
        assertThat(endpointInvoker.invoke(ANY_SERVICE_PATH, service = null, user = null).code).isEqualTo(403)
        assertThat(endpointInvoker.invoke(BACKEND_PATH, service = null, user = null).code).isEqualTo(403)
    }

    @Test
    fun `nginx is not a valid service`() {
        assertThat(endpointInvoker.invoke(ANY_SERVICE_PATH, service = "nginx", user = null).code).isEqualTo(403)
        assertThat(endpointInvoker.invoke(BACKEND_PATH, service = "nginx", user = null).code).isEqualTo(403)
    }

    @Test
    fun `common ingress is not a valid service`() {
        assertThat(
            endpointInvoker.invoke(ANY_SERVICE_PATH, service = COMMON_INGRESS_IDENTITY, user = null).code,
        ).isEqualTo(403)
        assertThat(
            endpointInvoker.invoke(BACKEND_PATH, service = COMMON_INGRESS_IDENTITY, user = null).code,
        ).isEqualTo(403)
    }

    @Test
    fun `edge ingress is not a valid service`() {
        assertThat(
            endpointInvoker.invoke(ANY_SERVICE_PATH, service = EDGE_INGRESS_IDENTITY, user = null).code,
        ).isEqualTo(403)
        assertThat(
            endpointInvoker.invoke(BACKEND_PATH, service = EDGE_INGRESS_IDENTITY, user = null).code,
        ).isEqualTo(403)
    }

    @Test
    fun `backend can access both`() {
        assertThat(endpointInvoker.invoke(ANY_SERVICE_PATH, service = "backend", user = null).code).isEqualTo(200)
        assertThat(endpointInvoker.invoke(BACKEND_PATH, service = "backend", user = null).code).isEqualTo(200)
    }

    @Test
    fun `backend-worker can access both`() {
        assertThat(endpointInvoker.invoke(ANY_SERVICE_PATH, service = "backend-worker", user = null).code).isEqualTo(200)
        assertThat(endpointInvoker.invoke(BACKEND_PATH, service = "backend-worker", user = null).code).isEqualTo(200)
    }

    @Test
    fun `backend and backend-worker cannot access catalogs path`() {
        assertThat(endpointInvoker.invoke(CATALOGS_PATH, service = "backend", user = null).code).isEqualTo(403)
        assertThat(endpointInvoker.invoke(CATALOGS_PATH, service = "backend-worker", user = null).code).isEqualTo(403)
    }

    @Test
    fun `catalogs can access catalogs path and any-service path but not backend path`() {
        assertThat(endpointInvoker.invoke(ANY_SERVICE_PATH, service = "catalogs", user = null).code).isEqualTo(200)
        assertThat(endpointInvoker.invoke(CATALOGS_PATH, service = "catalogs", user = null).code).isEqualTo(200)
        assertThat(endpointInvoker.invoke(BACKEND_PATH, service = "catalogs", user = null).code).isEqualTo(403)
    }

    @Test
    fun `catalogs-worker can access catalogs path and any-service path but not backend path`() {
        assertThat(endpointInvoker.invoke(ANY_SERVICE_PATH, service = "catalogs-worker", user = null).code).isEqualTo(200)
        assertThat(endpointInvoker.invoke(CATALOGS_PATH, service = "catalogs-worker", user = null).code).isEqualTo(200)
        assertThat(endpointInvoker.invoke(BACKEND_PATH, service = "catalogs-worker", user = null).code).isEqualTo(403)
    }

    @Test
    fun `brands can access any-service and brands paths`() {
        assertThat(endpointInvoker.invoke(ANY_SERVICE_PATH, service = "brands", user = null).code).isEqualTo(200)
        assertThat(endpointInvoker.invoke(BRANDS_PATH, service = "brands", user = null).code).isEqualTo(200)
    }

    @Test
    fun `brands-worker can access any-service and brands paths`() {
        assertThat(endpointInvoker.invoke(ANY_SERVICE_PATH, service = "brands-worker", user = null).code).isEqualTo(200)
        assertThat(endpointInvoker.invoke(BRANDS_PATH, service = "brands-worker", user = null).code).isEqualTo(200)
    }

    @Test
    fun `stacked access endpoint allows both services`() {
        assertThat(endpointInvoker.invoke(BACKEND_AND_BRANDS_PATH, service = "backend", user = null).code).isEqualTo(200)
        assertThat(endpointInvoker.invoke(BACKEND_AND_BRANDS_PATH, service = "backend-worker", user = null).code)
            .isEqualTo(200)
        assertThat(endpointInvoker.invoke(BACKEND_AND_BRANDS_PATH, service = "brands", user = null).code).isEqualTo(200)
        assertThat(endpointInvoker.invoke(BACKEND_AND_BRANDS_PATH, service = "brands-worker", user = null).code)
            .isEqualTo(200)
        assertThat(endpointInvoker.invoke(BACKEND_AND_BRANDS_PATH, service = "foo", user = null).code).isEqualTo(403)
    }

    @Test
    fun `service foo has AnyServiceAccess`() {
        assertThat(endpointInvoker.invoke(ANY_SERVICE_PATH, service = "foo", user = null).code).isEqualTo(200)
        assertThat(endpointInvoker.invoke(BACKEND_PATH, service = "foo", user = null).code).isEqualTo(403)
    }

    private class TestModule : KAbstractModule() {
        override fun configure() {
            install(TestMiskCoreModule())
            install(WebActionModule.create<TestAction>())
        }

        @Singleton
        @TagProductArea(ProductArea.TEST)
        class TestAction @Inject constructor() : WebAction {
            @Get(ANY_SERVICE_PATH)
            @AnyServiceAccess
            fun anyService(): String = "foo"

            @Get(BACKEND_PATH)
            @BackendAccess
            fun backend(): String = "bar"

            @Get(CATALOGS_PATH)
            @CatalogsAccess
            fun catalogs(): String = "test-catalogs"

            @Get(BRANDS_PATH)
            @BrandsAccess
            fun brands(): String = "test-brands"

            @Get(BACKEND_AND_BRANDS_PATH)
            @BackendAccess
            @BrandsAccess
            fun backendAndBrands(): String = "test-backend-and-brands"
        }
    }
}

private const val ANY_SERVICE_PATH = "/auth/any-service"
private const val BACKEND_PATH = "/auth/backend"
private const val BACKEND_AND_BRANDS_PATH = "/auth/backend-and-brands"
private const val BRANDS_PATH = "/auth/brands"
private const val CATALOGS_PATH = "/auth/catalogs"

private const val COMMON_INGRESS_IDENTITY = "common.ingress.serviceaccount.identity.linkerd.cluster.local"
private const val EDGE_INGRESS_IDENTITY = "edge.ingress.serviceaccount.identity.linkerd.cluster.local"
