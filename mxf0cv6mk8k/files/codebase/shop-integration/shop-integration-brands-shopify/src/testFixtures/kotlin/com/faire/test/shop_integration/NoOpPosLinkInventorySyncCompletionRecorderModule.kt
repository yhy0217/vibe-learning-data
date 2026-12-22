package com.faire.test.shop_integration

import com.faire.core.misk.inject.KAbstractModule
import com.faire.shop_integration.syncpos.PosLinkInventorySyncCompletionRecorder

/**
 * Inventory sync completion is recorded on retailer links, which live in the service root; brand tests have none.
 */
internal object NoOpPosLinkInventorySyncCompletionRecorderModule : KAbstractModule() {
    override fun configure() {
        bind<PosLinkInventorySyncCompletionRecorder>().toInstance(PosLinkInventorySyncCompletionRecorder { _, _ -> })
    }
}
