package com.faire.core.event

import com.faire.core.context.ActionScopedSyntheticTrafficContextModule
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.session.ActionScopedHttpServletRequestModule
import com.faire.core.session.ActionScopedRequestInformationModule
import com.faire.stateful_fake.StatefulFakeModule

object TestEventFilterDependenciesModule : KAbstractModule() {
    override fun configure() {
        install(object : StatefulFakeModule() {
            override fun configure() {
                // For Synthetic Traffic Event filter to work as it checks [SyntheticTrafficContext]
                install(ActionScopedHttpServletRequestModule)
                install(ActionScopedRequestInformationModule)
                install(ActionScopedSyntheticTrafficContextModule)
            }
        })
    }
}
