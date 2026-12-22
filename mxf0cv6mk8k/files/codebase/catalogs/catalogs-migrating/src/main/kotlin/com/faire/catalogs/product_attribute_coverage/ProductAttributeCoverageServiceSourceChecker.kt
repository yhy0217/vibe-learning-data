package com.faire.catalogs.product_attribute_coverage

import com.faire.common.TokenType.BRAND
import com.faire.multi_services.MigratingEntitySourceChecker

/**
 * Decides per brand whether the current service is the one that serves Product Attribute Coverage requests.
 * Can be called from either the monolith or catalogs, since it uses the current service name in the check.
 */
interface ProductAttributeCoverageServiceSourceChecker : MigratingEntitySourceChecker<BRAND>
