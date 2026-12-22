package com.faire.catalogs.bulk_products.validators

import com.faire.catalogs.bulk_products.validators.service.BrandCurrencyValidator
import com.faire.catalogs.bulk_products.validators.service.CaseSizeAndMOQProductValidator
import com.faire.catalogs.bulk_products.validators.service.CustomizationFieldsValidator
import com.faire.catalogs.bulk_products.validators.service.DataConsistencyValidator
import com.faire.catalogs.bulk_products.validators.service.DateTimeValidator
import com.faire.catalogs.bulk_products.validators.service.InventoryValidator
import com.faire.catalogs.bulk_products.validators.service.MandatoryColumnsForVbsValidator
import com.faire.catalogs.bulk_products.validators.service.MandatoryColumnsValidator
import com.faire.catalogs.bulk_products.validators.service.MeasurementsValidator
import com.faire.catalogs.bulk_products.validators.service.OptionNameAndValueValidator
import com.faire.catalogs.bulk_products.validators.service.ProductLevelDataValidator
import com.faire.catalogs.bulk_products.validators.service.ProductNameCollisionValidator
import com.faire.catalogs.bulk_products.validators.service.ProductOrOptionDataValidator
import com.faire.catalogs.bulk_products.validators.service.RestockDateValidator
import com.faire.core.misk.inject.KAbstractModule

/**
 * Binds the full set of [ProductOrOptionDataValidator]s used by the bulk product import pipeline.
 *
 * Shared between [com.faire.brand.BackendBrandBulkProductsModule] and component tests of
 * [com.faire.brand.product_xlsx.BulkProductImportValidationApplier] so that adding, removing, or
 * changing a validator in production is automatically reflected in test coverage.
 */
internal object BulkProductValidatorsModule : KAbstractModule() {
    override fun configure() {
        bindSet<ProductOrOptionDataValidator> {
            to<MandatoryColumnsValidator>()
            to<MandatoryColumnsForVbsValidator>()
            to<BrandCurrencyValidator>()
            to<DataConsistencyValidator>()
            to<CustomizationFieldsValidator>()
            to<CaseSizeAndMOQProductValidator>()
            to<OptionNameAndValueValidator>()
            to<ProductNameCollisionValidator>()
            to<ProductLevelDataValidator>()
            to<RestockDateValidator>()
            to<InventoryValidator>()
            to<MeasurementsValidator>()
            to<DateTimeValidator>()
        }
    }
}
