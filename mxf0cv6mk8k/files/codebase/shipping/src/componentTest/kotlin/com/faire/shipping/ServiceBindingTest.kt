package com.faire.shipping

import com.faire.core.env.ContainerType
import com.faire.core.env.FakeAwsRegions
import com.faire.core.env.SystemVars
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.DeploymentContext
import com.faire.misk.common.ServiceBindingBaseTest
import com.faire.shipping.ShippingModule.Companion.SHIPPING_APP_NAME
import com.faire.tasks.persistence.NoopTaskPersistenceModule
import com.google.inject.util.Modules
import misk.config.MiskConfig
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Timeout
import wisp.deployment.TESTING
import java.time.Duration
import java.util.concurrent.TimeUnit

private val DEPLOYMENT_CONTEXT = DeploymentContext(
    deployment = TESTING,
    containerType = ContainerType.DEVELOPMENT,
    region = FakeAwsRegions.create(),
)

private val SHIPPING_CONFIG: ShippingAppConfig = MiskConfig.load(SHIPPING_APP_NAME, TESTING)

private val SERVICE_MODULE = ShippingModule(
    deploymentContext = DEPLOYMENT_CONTEXT,
    config = SHIPPING_CONFIG,
)

@TagProductArea(ProductArea.SHIPPING)
internal class ServiceBindingTest : ServiceBindingBaseTest(
    serviceModule = SERVICE_MODULE,
    serviceTestTimeout = Duration.ofSeconds(60),
    databaseType = DatabaseType.MYSQL,
    // Stage.PRODUCTION eagerly loads GrpcReflectModule, which fails on shipping's Gradle test
    // classpath (easypost ↔ indigofair.data ↔ faire.shipping proto package cycle).
    useProductionStageForStartupTest = false,
) {
    override val knownUnboundWebActionQualifiedNames: Set<String> = super.knownUnboundWebActionQualifiedNames + setOf(
        // only installed in staging/prerelease/local via PersistenceAdminModule; shipping doesn't install that module
        "com.faire.persistence.admin.UpdateEntityTimestampAction",
    )

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    override fun `service starts and stops`() {
        // The shipping service shares the monolith's DB in production, so the task_runs table used by
        // RealDatabaseTaskRunRecordingService doesn't exist in the shipping-specific test DB. Override
        // with NoopTaskPersistenceModule so tasks don't fail at startup trying to record to task_runs.
        verifyStartUpAndShutdown(
            Modules.override(SERVICE_MODULE).with(NoopTaskPersistenceModule()),
            Duration.ofSeconds(60),
        )
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    fun `service starts and stops with fulfillment order shipping GER publish only`() {
        val configVars = SystemVars()
        configVars.overrideConfigValue("FULFILLMENT_ORDER_SHIPPING_GER_MODE", "ENABLED_PUBLISH_ONLY")
        val serviceModule = ShippingModule(
            deploymentContext = DEPLOYMENT_CONTEXT,
            config = SHIPPING_CONFIG,
            configVars = configVars,
        )
        verifyStartUpAndShutdown(
            Modules.override(serviceModule).with(NoopTaskPersistenceModule()),
            Duration.ofSeconds(60),
        )
    }

    // The shipping service runs against the monolith's full DB schema in production. The test DB
    // contains all backend tables, most of which the shipping service intentionally does not map.
    @Test
    override fun `no unmapped database tables`() = Unit
}
