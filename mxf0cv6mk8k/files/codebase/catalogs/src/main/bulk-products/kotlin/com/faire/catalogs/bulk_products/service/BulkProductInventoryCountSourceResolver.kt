package com.faire.catalogs.bulk_products.service

import com.faire.catalogs.inventory.api.BrandManagedInventoryLocationReader
import com.faire.catalogs.products.service.InventoryCountSource
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.persistence.ReadSession
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class BulkProductInventoryCountSourceResolver @Inject constructor(
    private val brandManagedInventoryLocationReader: BrandManagedInventoryLocationReader,
) {
    fun resolveInSession(session: ReadSession, brandToken: Token<BRAND>): InventoryCountSource {
        val brandLocationToken = brandManagedInventoryLocationReader.findBrandManagedLocationTokenInSession(
            session = session,
            brandToken = brandToken,
        ) ?: return InventoryCountSource.NoLocation
        return InventoryCountSource.BrandLocation(brandLocationToken)
    }
}
