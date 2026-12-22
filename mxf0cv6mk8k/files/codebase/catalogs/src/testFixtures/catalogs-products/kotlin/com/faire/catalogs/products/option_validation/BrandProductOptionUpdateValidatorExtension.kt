package com.faire.catalogs.products.option_validation

import com.faire.catalogs.products.option_validation.service.BrandProductOptionUpdateValidator

internal fun BrandProductOptionUpdateValidator.testProxy(): BrandProductOptionUpdateValidatorProxy =
    BrandProductOptionUpdateValidatorProxy(this)
