package com.faire.layout_compiler.producers

import com.faire.layout_compiler.ComponentDisplayPage
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.toComponentDisplayPage
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.producers.api.RunOnRequestThread
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@RunOnRequestThread
class ComponentDisplayPageProducer @Inject constructor() : Producer {
    @Produces
    fun produce(context: LayoutCompilerContext): ComponentDisplayPage = context.displayPage.toComponentDisplayPage()
}
