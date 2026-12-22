package com.faire.catalogs.product_attribute_coverage

import com.faire.catalogs.product_attribute_coverage.ProductAttributeCoverageMigratingSetting.PRODUCT_ATTRIBUTE_COVERAGE_CATALOGS_AS_SOURCE_OF_TRUTH_261202
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.env.ServiceName
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class RealProductAttributeCoverageServiceSourceChecker @Inject constructor(
    serviceName: ServiceName,
    private val settings: Settings,
) : ProductAttributeCoverageServiceSourceChecker {
    private val isCurrentlyInCatalogsService = serviceName.serviceName == CATALOGS_APP_NAME

    override fun getAndAssignIsSourceForToken(token: Token<BRAND>): Boolean {
        return isCurrentlyInCatalogsService ==
            settings.get(token, PRODUCT_ATTRIBUTE_COVERAGE_CATALOGS_AS_SOURCE_OF_TRUTH_261202)
    }

    internal companion object {
        internal const val CATALOGS_APP_NAME = "catalogs"
    }
}
