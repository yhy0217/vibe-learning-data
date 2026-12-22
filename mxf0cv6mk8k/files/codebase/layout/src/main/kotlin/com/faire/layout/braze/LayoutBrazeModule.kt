package com.faire.layout.braze

import com.faire.comms_planner.braze.eventsender.BrazeEventConfiguration
import com.faire.comms_planner.braze.eventsender.BrazeEventSenderModule
import com.faire.comms_planner.braze.eventsender.BrazeRecipientResolver
import com.faire.core.misk.inject.KAbstractModule
import com.faire.layout.search.SearchMissionsEmailBrazeEventSender
import com.faire.layout.search.SearchMissionsEmailEventParameters
import com.faire.vendor.braze.BrazeEventName

internal object LayoutBrazeModule : KAbstractModule() {
    override fun configure() {
        install(BrazeEventSenderModule())
        bind<BrazeRecipientResolver>().to<LayoutBrazeRecipientResolver>()
        install(
            BrazeEventConfiguration
                .builder<SearchMissionsEmailEventParameters>()
                .eventName(BrazeEventName.SEARCH_MISSIONS_EMAIL)
                .senderClass<SearchMissionsEmailBrazeEventSender>()
                .buildModule(),
        )
    }
}
