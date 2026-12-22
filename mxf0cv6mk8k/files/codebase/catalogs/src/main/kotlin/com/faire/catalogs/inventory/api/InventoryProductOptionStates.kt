package com.faire.catalogs.inventory.api

import com.faire.catalogs.products.ProductStatesMixin
import org.joda.time.DateTime

interface InventoryProductOptionStates : ProductStatesMixin {
    val backorderedUntilDate: DateTime?
}
