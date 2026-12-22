package com.faire.catalogs.inventory

import com.faire.catalogs.inventory.api.InventoryLocationReader
import com.faire.catalogs.products.inventory.toProto
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.test.ResettableFake
import com.faire.persistence.ReadSession
import com.faire.proto.data.InventoryLocation
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.util.concurrent.ConcurrentHashMap

@Singleton
class FakeInventoryLocationReader @Inject constructor() : InventoryLocationReader, ResettableFake {
    private val locationsByBrand = ConcurrentHashMap<Token<BRAND>, List<InventoryLocation>>()

    fun setLocations(brandToken: Token<BRAND>, locations: List<InventoryLocation>) {
        locationsByBrand[brandToken] = locations
    }

    override fun getInventoryLocationsInSession(
        session: ReadSession,
        brandToken: Token<BRAND>,
        managedBy: InventoryLocationManagedBy?,
    ): List<InventoryLocation> = locationsByBrand[brandToken].orEmpty()
        .filter { managedBy == null || it.managedBy == managedBy.toProto() }

    override fun reset() {
        locationsByBrand.clear()
    }
}
