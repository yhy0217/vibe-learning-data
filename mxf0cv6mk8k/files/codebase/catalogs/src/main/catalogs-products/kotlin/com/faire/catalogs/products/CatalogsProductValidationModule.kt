package com.faire.catalogs.products

import com.faire.catalogs.products.option_validation.service.BrandProductOptionUpdateValidator
import com.faire.catalogs.products.option_validation.service.ProductOptionGTINValidator
import com.faire.catalogs.products.option_validation.service.ProductOptionOrderabilityValidator
import com.faire.catalogs.products.option_validation.service.ProductOptionPreorderDetailsValidator
import com.faire.catalogs.products.option_validation.service.ProductOptionPrepackValidator
import com.faire.catalogs.products.option_validation.service.ProductOptionPriceValidator
import com.faire.catalogs.products.option_validation.service.ProductOptionTariffCodeLengthValidator
import com.faire.catalogs.products.service.BrandProductPriceValidator
import com.faire.catalogs.products.service.RealBrandProductPriceValidator
import com.faire.core.misk.inject.KAbstractModule

/**
 * Module for product validation bindings.
 */
internal object CatalogsProductValidationModule : KAbstractModule() {
    override fun configure() {
        bind<BrandProductPriceValidator>().to<RealBrandProductPriceValidator>()

        bindSet<BrandProductOptionUpdateValidator> {
            to<ProductOptionGTINValidator>()
            to<ProductOptionOrderabilityValidator>()
            to<ProductOptionPreorderDetailsValidator>()
            to<ProductOptionPrepackValidator>()
            to<ProductOptionPriceValidator>()
            to<ProductOptionTariffCodeLengthValidator>()
        }
    }
}
