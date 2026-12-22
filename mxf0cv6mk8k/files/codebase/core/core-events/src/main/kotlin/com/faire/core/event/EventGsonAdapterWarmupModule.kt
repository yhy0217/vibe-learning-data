package com.faire.core.event

import com.faire.core.gson.GsonAdapterWarmTarget
import com.faire.core.gson.GsonAdapterWarmupModule
import com.faire.core.misk.inject.KAbstractModule

/**
 * Pre-builds Gson adapters for event payloads before consumers start deserializing.
 */
object EventGsonAdapterWarmupModule : KAbstractModule() {
    override fun configure() {
        install(GsonAdapterWarmupModule)
        bindSet<GsonAdapterWarmTarget> {
            to<EventPayloadWarmTarget>()
        }
    }
}
