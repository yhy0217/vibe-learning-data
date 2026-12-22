package com.faire.categories

import com.faire.category.navigation.WarehouseSaleEligibilityDataLoader
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.common.toDateTime
import com.faire.common.toToken
import com.faire.flash_sales.WarehouseSaleManager
import com.faire.layout.LayoutEntitiesProvider
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class LayoutWarehouseSaleEligibilityDataLoader @Inject constructor(
    private val warehouseSaleManager: WarehouseSaleManager,
    private val layoutEntitiesProvider: LayoutEntitiesProvider,
) : WarehouseSaleEligibilityDataLoader {
    override fun isSaleOn(): Boolean = warehouseSaleManager.isSaleOn()

    override fun isRetailerEligibleForWarehouseSale(retailerToken: Token<RETAILER>): Boolean {
        val retailer = layoutEntitiesProvider.getLayoutRetailer(retailerToken) ?: return false
        return warehouseSaleManager.isRetailerEligibleForWarehouseSale(
            retailerOwnerUserToken = retailer.ownerUserToken!!.toToken(),
            retailerCountry = retailer.countryCode,
            retailerCreatedAt = retailer.createdAtMillis!!.toDateTime(),
        )
    }
}
