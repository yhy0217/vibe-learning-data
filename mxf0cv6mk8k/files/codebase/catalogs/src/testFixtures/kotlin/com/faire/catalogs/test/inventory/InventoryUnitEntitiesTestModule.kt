package com.faire.catalogs.test.inventory

import com.faire.catalogs.inventory.persistence.entities.DbCatalogsProductOptionAvailableInventoryUnit
import com.faire.catalogs.inventory.persistence.entities.DbCatalogsProductOptionLocationAvailableInventoryUnit
import com.faire.catalogs.inventory.persistence.entities.DbCatalogsProductOptionLocationCommittedInventoryUnit
import com.faire.catalogs.inventory.persistence.entities.DbCatalogsProductOptionLocationOnHandInventoryUnit
import com.faire.catalogs.inventory.persistence.entities.DbInventoryLocation
import com.faire.persistence.DbEntity
import com.faire.persistence.inject.AbstractEntitiesModule
import kotlin.reflect.KClass

object InventoryUnitEntitiesTestModule : AbstractEntitiesModule() {
    override val entities: Set<KClass<out DbEntity>> = setOf(
        DbCatalogsProductOptionAvailableInventoryUnit::class,
        DbCatalogsProductOptionLocationAvailableInventoryUnit::class,
        DbCatalogsProductOptionLocationCommittedInventoryUnit::class,
        DbCatalogsProductOptionLocationOnHandInventoryUnit::class,
        DbInventoryLocation::class,
    )
}
