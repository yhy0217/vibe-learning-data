package com.faire.catalogs.prepack.actions

import com.faire.catalogs.prepack.endpoint.CreateOrUpdatePrepackBatchAction
import com.faire.catalogs.prepack.endpoint.GetPrepackConfigsAction
import com.faire.catalogs.prepack.endpoint.InternalBulkCreatePrepacksAction
import com.faire.catalogs.prepack.endpoint.InternalBulkDeletePrepacksAction
import com.faire.catalogs.prepack.endpoint.InternalBulkUpdatePrepacksAction
import com.faire.core.misk.inject.KAbstractModule
import misk.web.WebActionModule

internal object PrepackActionsModule : KAbstractModule() {
    override fun configure() {
        install(WebActionModule.create<CreateOrUpdatePrepackBatchAction>())
        install(WebActionModule.create<GetPrepackConfigsAction>())
        install(WebActionModule.create<InternalBulkCreatePrepacksAction>())
        install(WebActionModule.create<InternalBulkUpdatePrepacksAction>())
        install(WebActionModule.create<InternalBulkDeletePrepacksAction>())
    }
}
