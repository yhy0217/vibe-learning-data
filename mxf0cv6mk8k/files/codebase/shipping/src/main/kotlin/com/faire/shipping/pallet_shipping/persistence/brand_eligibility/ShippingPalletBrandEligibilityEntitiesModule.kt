package com.faire.shipping.pallet_shipping.persistence.brand_eligibility

import com.faire.persistence.DbEntity
import com.faire.persistence.inject.AbstractEntitiesModule
import kotlin.reflect.KClass

object ShippingPalletBrandEligibilityEntitiesModule : AbstractEntitiesModule() {
    override val entities: Set<KClass<out DbEntity>> = setOf(DbPalletShippingBrandEligibility::class)
}
