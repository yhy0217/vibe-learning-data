package com.faire.catalogs.products.validation

import com.faire.catalogs.products.validation.service.BrandProductUpdateValidator

internal fun BrandProductUpdateValidator.testProxy(): BrandProductUpdateValidatorProxy =
    BrandProductUpdateValidatorProxy(this)
