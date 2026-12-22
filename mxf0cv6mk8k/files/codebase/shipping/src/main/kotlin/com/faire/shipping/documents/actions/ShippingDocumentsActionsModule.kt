package com.faire.shipping.documents.actions

import com.faire.core.misk.inject.KAbstractModule
import misk.web.WebActionModule

object ShippingDocumentsActionsModule : KAbstractModule() {
    override fun configure() {
        install(WebActionModule.create<GetShippingDocumentsAction>())
        install(WebActionModule.create<UploadShippingDocumentsAction>())
    }
}
