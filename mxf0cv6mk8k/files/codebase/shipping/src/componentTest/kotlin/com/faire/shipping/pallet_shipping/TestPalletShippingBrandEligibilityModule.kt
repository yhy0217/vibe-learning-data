package com.faire.shipping.pallet_shipping

import com.faire.core.inject.typeLiteral
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.common.BaseFaireMiskTestModule
import com.faire.persistence.DbDisplayableEntity
import com.faire.persistence.DbImageEntity
import com.faire.persistence.DisplayableEntityFinder
import com.faire.persistence.TestCockroachDbModule
import com.faire.shipments.ShippingAppName.SHIPPING_APP_NAME
import com.faire.shipments.ShippingAppName.SHIPPING_CRDB_MIGRATION_PATH
import com.faire.shipments.ShippingCrdbSchemaSuppressionsModule
import com.faire.shipping.ShippingAppConfig
import com.faire.shipping.pallet_shipping.persistence.brand_eligibility.ShippingPalletBrandEligibilityEntitiesModule
import com.google.inject.multibindings.Multibinder
import misk.config.ConfigModule
import misk.config.MiskConfig
import misk.inject.ReusableTestModule
import wisp.deployment.TESTING

@TagProductArea(ProductArea.SHIPPING)
internal class TestPalletShippingBrandEligibilityModule : ReusableTestModule() {
    override fun configure() {
        val config = MiskConfig.load<ShippingAppConfig>(SHIPPING_APP_NAME, TESTING)
        install(ConfigModule.create(SHIPPING_APP_NAME, config))
        install(
            BaseFaireMiskTestModule(
                serviceName = SHIPPING_APP_NAME,
                webConfig = config.web,
                installSettings = true,
                installNoopStringTranslator = true,
            ),
        )
        install(TestCockroachDbModule(SHIPPING_APP_NAME, migrationResourcePath = SHIPPING_CRDB_MIGRATION_PATH))
        install(ShippingPalletBrandEligibilityEntitiesModule)
        install(ShippingCrdbSchemaSuppressionsModule)
        Multibinder.newSetBinder(
            binder(),
            typeLiteral<DisplayableEntityFinder<DbDisplayableEntity<DbImageEntity>, DbImageEntity>>(),
        )
    }
}
