package com.faire.catalogs.bulk_products

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.multi_services.MigratingEntitySourceChecker

/**
 * Provides methods to check the source of truth for any operations related to bulk product
 * import/export. Can be called from either the monolith or catalogs, since it uses the current
 * app name in the check.
 */
interface BulkProductsServiceSourceChecker : MigratingEntitySourceChecker<BRAND> {
    fun isSourceForBrand(brandToken: Token<BRAND>): Boolean
    fun requireSourceOfTruthForBrand(brandToken: Token<BRAND>)
    fun overrideSourceOfTruthForBrandToCatalogs(brandToken: Token<BRAND>)

    override fun getAndAssignIsSourceForToken(token: Token<BRAND>): Boolean {
        return isSourceForBrand(token)
    }

    /**
     * Filters values that are in the source service
     */
    fun <V : Any> filterEnabledValuesInSourceService(
        values: Collection<V>,
        nullableIdentifierSelector: V.() -> Token<BRAND>?,
    ): Sequence<V>
}
