package com.faire.carts.producers

import com.faire.carts.CoreCartSetting.ENABLE_SAVE_FOR_LATER_FAIRE_SOURCE_260203
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class IsSavedForLaterFaireSourceEnabledProducer @Inject internal constructor(
    private val settings: Settings,
) : Producer {
    @Produces
    fun produces(sessionData: SessionData): Boolean {
        val retailerSessionData = RetailerSessionData.fromSessionData(sessionData) ?: return false
        return settings.get(retailerSessionData, ENABLE_SAVE_FOR_LATER_FAIRE_SOURCE_260203)
    }
}
