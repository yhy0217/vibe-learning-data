package com.faire.catalogs.admin_restock

import com.faire.catalogs.admin_restock.endpoint.SubscribeAdminRestockNotificationAction
import com.faire.core.misk.inject.KAbstractModule
import misk.web.WebActionModule

object AdminRestockWebActionsModule : KAbstractModule() {
    override fun configure() {
        install(WebActionModule.create<SubscribeAdminRestockNotificationAction>())
    }
}
