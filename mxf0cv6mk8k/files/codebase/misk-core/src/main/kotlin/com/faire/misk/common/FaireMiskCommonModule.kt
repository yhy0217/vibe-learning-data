package com.faire.misk.common

import com.faire.common.Randoms
import com.faire.common.RealRandoms
import com.faire.core.misk.inject.KAbstractModule
import com.faire.misk.web.marshall.MarshallerResponseHolderModule
import io.opentracing.Tracer
import io.opentracing.util.GlobalTracer

internal class FaireMiskCommonModule : KAbstractModule() {
    override fun configure() {
        bind<Tracer>().toInstance(GlobalTracer.get())
        bind<Randoms>().to<RealRandoms>()
        install(MarshallerResponseHolderModule)
    }
}
