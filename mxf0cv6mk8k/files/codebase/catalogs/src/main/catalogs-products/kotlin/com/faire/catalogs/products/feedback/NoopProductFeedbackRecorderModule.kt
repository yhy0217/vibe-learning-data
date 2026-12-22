package com.faire.catalogs.products.feedback

import com.faire.catalogs.products.feedback.service.NoopProductFeedbackRecorder
import com.faire.core.misk.inject.KAbstractModule
import com.faire.product.ProductFeedbackRecorder

internal object NoopProductFeedbackRecorderModule : KAbstractModule() {
    override fun configure() {
        bind<ProductFeedbackRecorder>().to<NoopProductFeedbackRecorder>()
    }
}
