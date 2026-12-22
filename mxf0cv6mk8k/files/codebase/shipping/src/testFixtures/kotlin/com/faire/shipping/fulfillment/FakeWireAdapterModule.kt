package com.faire.shipping.fulfillment

import com.faire.core.cache.FakeWireAdapter
import com.faire.core.cache.WireAdapter
import com.faire.core.misk.inject.KAbstractModule

internal object FakeWireAdapterModule : KAbstractModule() {
    override fun configure() {
        bind<WireAdapter>().toInstance(FakeWireAdapter)
    }
}
