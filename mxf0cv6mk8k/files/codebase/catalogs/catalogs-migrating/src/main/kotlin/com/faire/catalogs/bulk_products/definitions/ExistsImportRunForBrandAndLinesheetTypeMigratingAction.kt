package com.faire.catalogs.bulk_products.definitions

import com.faire.catalogs.proto.bulk_products.ExistsImportRunForBrandAndLinesheetTypeRequest
import com.faire.catalogs.proto.bulk_products.ExistsImportRunForBrandAndLinesheetTypeResponse

interface ExistsImportRunForBrandAndLinesheetTypeMigratingAction {
    fun existsImportRunForBrandAndLinesheetType(
        request: ExistsImportRunForBrandAndLinesheetTypeRequest,
    ): ExistsImportRunForBrandAndLinesheetTypeResponse
}
