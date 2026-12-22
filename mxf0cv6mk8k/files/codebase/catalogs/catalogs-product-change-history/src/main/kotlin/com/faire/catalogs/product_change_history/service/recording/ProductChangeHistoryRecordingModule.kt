package com.faire.catalogs.product_change_history.service.recording

import com.faire.catalogs.product_change_history.service.recording.metrics.RealProductChangeHistoryRecordingInstrumentation
import com.faire.core.misk.inject.KAbstractModule

internal object ProductChangeHistoryRecordingModule : KAbstractModule() {
    override fun configure() {
        bind<ProductChangeHistoryEntryEnricher>().to<RealProductChangeHistoryEntryEnricher>()
        bind<ProductChangeHistoryValidator>().to<RealProductChangeHistoryValidator>()
        bind<ProductChangeHistoryRecordingInstrumentation>().to<RealProductChangeHistoryRecordingInstrumentation>()
        bind<ProductChangeHistorySettingsChecker>().to<RealProductChangeHistorySettingsChecker>()
    }
}
