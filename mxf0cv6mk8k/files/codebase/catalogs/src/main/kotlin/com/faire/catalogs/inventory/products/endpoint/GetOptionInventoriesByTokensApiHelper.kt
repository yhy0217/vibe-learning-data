package com.faire.catalogs.inventory.products.endpoint

import com.faire.api.ApiException.Companion.unauthorized
import com.faire.catalogs.inventory.api.InventoryLocationReader
import com.faire.catalogs.inventory.api.InventoryQuantitiesByLocationReader
import com.faire.catalogs.inventory.api.ProductOptionInventoryQueryableFetcher
import com.faire.catalogs.inventory.api.quantitiesByInventoryLocationToken
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.session.SessionDataProvider
import com.faire.persistence.Transactor
import com.faire.proto.data.GetOptionInventoriesByTokenResponse
import com.faire.proto.data.ProductOptionLocationInventoryQuantities
import com.faire.settings.FulfilledByFaireSetting.ENABLE_FBF_MULTI_LOCATION_261026
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Helper for sharing catalogs getOptionInventoriesByTokens code during migration
 */
@Singleton
internal class GetOptionInventoriesByTokensApiHelper @Inject constructor(
    private val sessionDataProvider: SessionDataProvider,
    private val productOptionInventoryQueryableFetcher: ProductOptionInventoryQueryableFetcher,
    private val inventoryLocationReader: InventoryLocationReader,
    private val inventoryQuantitiesByLocationReader: InventoryQuantitiesByLocationReader,
    private val settings: Settings,
    private val transactor: Transactor,
) {

    fun getOptionInventoriesByTokens(
        productOptionTokens: Set<Token<PRODUCT_OPTION>>,
    ): GetOptionInventoriesByTokenResponse {
        val userSession = sessionDataProvider.getOrThrow()
        val brandToken = userSession.brandToken
            ?: userSession.editingAsBrandToken
            ?: throw unauthorized()

        return transactor.callPrimaryReadOnly { session ->
            val inventoriesByProductOptionToken = productOptionInventoryQueryableFetcher.getForProductOptionTokens(
                session = session,
                brandToken = brandToken,
                productOptionTokens = productOptionTokens,
            ).mapKeys { it.key.id }
            if (!settings.get(brandToken, ENABLE_FBF_MULTI_LOCATION_261026)) {
                return@callPrimaryReadOnly GetOptionInventoriesByTokenResponse(
                    inventoriesByProductOptionToken = inventoriesByProductOptionToken,
                )
            }

            val quantitiesByLocation = inventoryQuantitiesByLocationReader.getQuantitiesByLocationInSession(
                session = session,
                brandToken = brandToken,
                productOptionTokens = productOptionTokens,
            )
            GetOptionInventoriesByTokenResponse(
                inventoriesByProductOptionToken = inventoriesByProductOptionToken,
                inventoryLocations = inventoryLocationReader.getInventoryLocationsInSession(
                    session = session,
                    brandToken = brandToken,
                    managedBy = null,
                ),
                locationInventoriesByProductOptionToken = productOptionTokens.associate { productOptionToken ->
                    productOptionToken.id to ProductOptionLocationInventoryQuantities(
                        quantitiesByInventoryLocationToken = quantitiesByLocation
                            .quantitiesByInventoryLocationToken(productOptionToken)
                            .mapKeys { it.key.id },
                    )
                },
            )
        }
    }
}
