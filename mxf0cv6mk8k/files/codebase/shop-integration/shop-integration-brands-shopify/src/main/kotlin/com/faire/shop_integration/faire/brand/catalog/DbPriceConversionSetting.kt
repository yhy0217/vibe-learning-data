package com.faire.shop_integration.faire.brand.catalog

import com.faire.persistence.LoggedEntity
import javax.persistence.Column
import javax.persistence.Embeddable

@LoggedEntity
@Embeddable
internal class DbPriceConversionSetting {
    @Column(name = "retail_price_percentage")
    var retail_price_percentage: Long = DEFAULT_SOURCE_OF_TRUTH_PRICE_PERCENTAGE

    @Column(name = "wholesale_price_percentage")
    var wholesale_price_percentage: Long = 50

    // TODO (Jessica): make these vals
    fun isRetailPriceSourceOfTruth(): Boolean = retail_price_percentage == DEFAULT_SOURCE_OF_TRUTH_PRICE_PERCENTAGE
    fun isWholesalePriceSourceOfTruth(): Boolean = wholesale_price_percentage == DEFAULT_SOURCE_OF_TRUTH_PRICE_PERCENTAGE

    companion object {
        const val DEFAULT_SOURCE_OF_TRUTH_PRICE_PERCENTAGE = 100L
    }
}
