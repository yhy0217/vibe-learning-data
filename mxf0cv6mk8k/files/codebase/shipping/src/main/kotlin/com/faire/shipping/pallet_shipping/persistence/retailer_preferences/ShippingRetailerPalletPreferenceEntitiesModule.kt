package com.faire.shipping.pallet_shipping.persistence.retailer_preferences

import com.faire.persistence.DbEntity
import com.faire.persistence.inject.AbstractEntitiesModule
import kotlin.reflect.KClass

object ShippingRetailerPalletPreferenceEntitiesModule : AbstractEntitiesModule() {
    override val entities: Set<KClass<out DbEntity>> = setOf(DbRetailerAddressPalletPreference::class)
}
