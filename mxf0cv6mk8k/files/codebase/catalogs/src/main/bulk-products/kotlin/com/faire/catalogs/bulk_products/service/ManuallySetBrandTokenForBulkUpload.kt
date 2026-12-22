package com.faire.catalogs.bulk_products.service

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import jakarta.inject.Inject
import misk.scope.ActionScopedProvider
import java.util.Optional

/**
 * A container for manually setting brand token of the target brand
 * so that we can be sure that there is a brand token
 * in the context of a bulk upload export. This is most useful for BPOs/MAKER_EDITORs that
 * are not brands, but the request does not include the editAsBrand query parameter
 *
 * Also see [EditAsBrandFilter] to understand how editAsBrandToken is set
 *
 * While this can be used on imports, it is not really needed due to import jobs inheriting from
 * [EntitySpecificMqJob] and providing the [EntitySpecificMqJob.currentUserEntity]
 */
internal data class ManuallySetBrandTokenForBulkUpload(var token: Token<BRAND>? = null)

/**
 * Install using:
 * bindProvider(
 *     type = object : TypeLiteral<Optional<ManuallySetBrandTokenForBulkUpload>>() {},
 *     providerType = ActionScopedManuallySetBrandTokenForBulkUploadProvider::class,
 * )
 *
 * Inject using:
 * private val brandTokenProvider: ActionScopedOptional<ManuallySetBrandTokenForBulkUpload>,
 *
 * Using [Optional] so that we can leverage [ActionScopedOptional] fallback mechanism when not in action scope
 */
internal class ActionScopedManuallySetBrandTokenForBulkUploadProvider @Inject constructor() :
    ActionScopedProvider<Optional<ManuallySetBrandTokenForBulkUpload>> {
    override fun get(): Optional<ManuallySetBrandTokenForBulkUpload> {
        return Optional.of(ManuallySetBrandTokenForBulkUpload())
    }
}
