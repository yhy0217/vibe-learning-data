package com.faire.layout

import com.faire.core.env.ContainerType
import com.faire.core.env.FakeAwsRegions
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.migrating.LayoutServiceConstants.LAYOUT_APP_NAME
import com.faire.misk.DeploymentContext
import com.faire.misk.common.ServiceBindingBaseTest
import misk.config.MiskConfig
import wisp.deployment.TESTING
import java.time.Duration

// Checks that bindings are satisfied by starting the service.
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class ServiceBindingTest : ServiceBindingBaseTest(
    serviceModule = LayoutAppModule(
        deploymentContext = DeploymentContext(
            deployment = TESTING,
            containerType = ContainerType.DEVELOPMENT,
            region = FakeAwsRegions.create(),
        ),
        config = MiskConfig.load(LAYOUT_APP_NAME, TESTING),
    ),
    serviceTestTimeout = Duration.ofSeconds(60),
    databaseType = DatabaseType.COCKROACHDB,
)
