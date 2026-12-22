package com.faire.catalogs.bulk_products.validators.service

import org.joda.time.DateTime

internal object PrepackRestockDateCheck {
    fun isRejected(isPrePack: Boolean, restockDate: DateTime?): Boolean =
        isPrePack && restockDate != null
}
