package com.faire.catalogs.bulk_products.validators.service

import com.faire.proto.data.FaireMoney
import com.faire.xlsx.columns.EditablePriceColumn

internal object PrepackProductLevelChecks {
    sealed interface Error {
        object TesterPriceOnPrepack : Error
        object CustomizationsOnPrepack : Error
    }

    fun check(testerPrice: FaireMoney?, hasCustomization: Boolean?): Error? {
        if (testerPrice?.takeIf { it != EditablePriceColumn.BLANK } != null) {
            return Error.TesterPriceOnPrepack
        }
        if (hasCustomization == true) {
            return Error.CustomizationsOnPrepack
        }
        return null
    }
}
