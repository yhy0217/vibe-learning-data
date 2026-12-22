package com.faire.catalogs.products.bulk_editor

import com.faire.catalogs.products.bulk_editor.endpoint.BulkEditorViewsAction
import com.faire.core.misk.inject.KAbstractModule
import misk.web.WebActionModule

internal object BulkEditorViewsModule : KAbstractModule() {
    override fun configure() {
        install(WebActionModule.create<BulkEditorViewsAction>())
    }
}
