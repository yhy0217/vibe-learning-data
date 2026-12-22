package com.faire.core.jobqueue

import com.faire.core.misk.inject.KAbstractModule

object FakeJobLockerModule : KAbstractModule() {
    override fun configure() {
        bind<JobLocker>().to<FakeJobLocker>()
    }
}
