package com.faire.carts.braze

import com.faire.comms_planner.braze.eventsender.BrazeEventSenderModule
import com.faire.comms_planner.braze.eventsender.BrazeRecipientResolver
import com.faire.core.misk.inject.KAbstractModule

internal object CartsBrazeModule : KAbstractModule() {
    override fun configure() {
        install(BrazeEventSenderModule())
        bind<BrazeRecipientResolver>().to<CartsBrazeRecipientResolver>()
    }
}
