package com.faire.unlisted_products

import com.faire.core.misk.inject.KAbstractModule
import com.faire.unlisted_products.actions.AcceptUnlistedProductsAction
import com.faire.unlisted_products.actions.AssociateUnlistedProductsAction
import com.faire.unlisted_products.actions.CreateOrUpdateUnlistedProductsAction
import com.faire.unlisted_products.actions.GetUnlistedProductCountAction
import com.faire.unlisted_products.actions.GetUnlistedProductsAction
import com.faire.unlisted_products.actions.RejectUnlistedProductsAction
import misk.web.WebActionModule

internal object UnlistedProductsActionsModule : KAbstractModule() {
    override fun configure() {
        // Client-facing actions
        install(WebActionModule.create<CreateOrUpdateUnlistedProductsAction>())
        install(WebActionModule.create<GetUnlistedProductsAction>())
        install(WebActionModule.create<AcceptUnlistedProductsAction>())
        install(WebActionModule.create<RejectUnlistedProductsAction>())

        // Internal actions
        install(WebActionModule.create<GetUnlistedProductCountAction>())
        install(WebActionModule.create<AssociateUnlistedProductsAction>())
    }
}
