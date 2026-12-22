package com.faire.core.jobqueue

import com.faire.core.misk.inject.KAbstractModule

object JobLockerModule : KAbstractModule() {
    override fun configure() {
        bind<JobLocker>().to<RealJobLocker>()
    }
}
