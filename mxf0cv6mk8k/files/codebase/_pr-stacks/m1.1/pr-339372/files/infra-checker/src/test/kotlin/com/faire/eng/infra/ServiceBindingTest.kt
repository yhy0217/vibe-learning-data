package com.faire.eng.infra

import com.faire.core.env.ContainerType
import com.faire.core.env.FakeAwsRegions
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.eng.infra.InfraCheckerModule.Companion.INFRA_CHECKER_APP_NAME
import com.faire.misk.DeploymentContext
import com.faire.misk.common.ServiceBindingBaseTest
import misk.config.MiskConfig
import wisp.deployment.TESTING

@TagProductArea(ProductArea.AWS_INFRA)
internal class ServiceBindingTest : ServiceBindingBaseTest(
    serviceModule = InfraCheckerModule(
        deploymentContext = DeploymentContext(
            deployment = TESTING,
            containerType = ContainerType.DEVELOPMENT,
            region = FakeAwsRegions.create(),
        ),
        config = MiskConfig.load(INFRA_CHECKER_APP_NAME, TESTING),
    ),
    databaseType = DatabaseType.NONE,
) {
    override val knownUnboundWebActionQualifiedNames: Set<String> = super.knownUnboundWebActionQualifiedNames + setOf(
        // this service does not install FaireMiskServiceModule for some reason, so these actions are not installed
        "com.faire.misk.backfila.GetNextBatchRangeAction",
        "com.faire.misk.backfila.PrepareBackfillAction",
        "com.faire.misk.backfila.RunBatchAction",
        "com.faire.misk.event.EventBackfillAction",
        "com.faire.misk.event.StartNamedEntityBackfillAction",
        "com.faire.misk.tasks.TasksAction",
        "com.faire.misk.timeturner.GetOwnedEntitiesAction",
        // Only installed when RUN_WITH_OIDC_PROXY=true; the default ServiceBindingTest setup runs with
        // RUN_WITH_OIDC_PROXY unset (=false), so the SSO-only action is intentionally unbound here.
        "com.faire.eng.infra.sso.actions.SessionDataReflectionAction",
    )
}
