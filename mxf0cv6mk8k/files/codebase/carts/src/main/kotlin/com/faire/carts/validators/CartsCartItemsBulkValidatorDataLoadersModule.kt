package com.faire.carts.validators

import com.faire.core.misk.inject.KAbstractModule

object CartsCartItemsBulkValidatorDataLoadersModule : KAbstractModule() {
    override fun configure() {
        bind<FreeDisplayCartItemsBulkValidator.DataLoader>().to<CartsFreeDisplayCartItemsBulkValidatorDataLoader>()
        bind<StaleOpenSizingMOQCartItemsBulkValidator.DataLoader>()
            .to<CartsStaleOpenSizingMOQCartItemsBulkValidatorDataLoader>()
    }
}
