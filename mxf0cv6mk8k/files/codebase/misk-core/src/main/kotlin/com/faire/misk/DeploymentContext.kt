package com.faire.misk

import com.faire.core.env.AwsRegion
import com.faire.core.env.ContainerType
import wisp.deployment.Deployment

class DeploymentContext(
    val deployment: Deployment,
    val containerType: ContainerType,
    val region: AwsRegion,
)
