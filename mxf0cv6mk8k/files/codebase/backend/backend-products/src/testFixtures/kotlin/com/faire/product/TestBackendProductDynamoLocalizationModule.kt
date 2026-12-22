package com.faire.product

import com.faire.common.TokenType
import com.faire.core.localization.persistence.TestLocalizationDynamoModule
import com.faire.core.misk.inject.KAbstractModule
import com.faire.localization.bindDynamoLocalizationSettingsReadGate
import com.faire.product.BackendProductLocalizationSettings.ENABLE_DYNAMO_LOCALIZATION_FOR_BACKEND_PRODUCTS_260724

object TestBackendProductDynamoLocalizationModule : KAbstractModule() {
    override fun configure() {
        install(TestLocalizationDynamoModule)

        binder().bindDynamoLocalizationSettingsReadGate(
            TokenType.PRODUCT,
            ENABLE_DYNAMO_LOCALIZATION_FOR_BACKEND_PRODUCTS_260724,
        )
    }
}
