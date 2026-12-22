package com.faire.misk.lifecycle

import com.faire.core.lifecycle.LifecyclePhases
import com.faire.core.lifecycle.StartingServiceModule
import com.faire.core.misk.inject.KAbstractModule
import misk.web.jetty.JettyService

/**
 * A module that binds misk's [JettyService] into Faire's [LifecyclePhases.STARTING_STOPPED] phases.
 */
internal class MiskWebServerLifecycleModule : KAbstractModule() {
    override fun configure() {
        install(StartingServiceModule<PreJettyService> { it.enhancedBy<JettyService>() })
        install(StartingServiceModule<PostJettyService> { it.dependsOn<JettyService>() })
    }
}
