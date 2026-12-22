package com.faire.pdp.margin_flag

import com.faire.core.misk.inject.KAbstractModule

/** Binds the Dynamo-backed stores and the category name lookup behind the PDP good margin flag. */
object GoodMarginFlagModule : KAbstractModule() {
    override fun configure() {
        bind<GoodMarginFlagExcludedOptionsStore>().to<GoodMarginFlagExcludedOptionsDynamoBackedDataProvider>()
        bind<GoodMarginFlagCategoryMedianStore>().to<GoodMarginFlagCategoryMediansDynamoBackedDataProvider>()
        bind<GoodMarginFlagCategoryNames>().to<CategoryTreeGoodMarginFlagCategoryNames>()
    }
}
