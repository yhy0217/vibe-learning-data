package com.faire.catalogs.admin_restock.service

import com.faire.catalogs.admin_restock.service.AdminRestockSlackMessageFormatter.RestockMessageInput
import com.faire.catalogs.admin_restock.service.AdminRestockSlackMessageFormatter.WaitingRetailer
import com.faire.catalogs.persistence.queries.BrandQueries
import com.faire.catalogs.persistence.queries.ProductOptionQueries
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.RETAILER
import com.faire.common.UrlFactory
import com.faire.persistence.ReadSession
import com.faire.products.inventory.OptionInventoryKey
import com.faire.products.inventory.ProductOptionAvailableInventoryFetcher
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Gathers what the restock Slack DM shows for one product option: brand, product and option names, the units available
 * to buy, and the retailers the admin subscribed on behalf of. Retailer names live outside catalogs, so each retailer
 * is shown by token and linked to its admin page.
 */
@Singleton
internal class AdminRestockNotificationDataAssembler @Inject constructor(
    private val availableInventoryFetcher: ProductOptionAvailableInventoryFetcher,
    private val urlFactoryBuilderProvider: UrlFactory.Builder.Provider,
) {
    /**
     * Returns null when there is nothing to send: the option has no units available to buy (a product-level restock
     * event covers every option of the product, including ones still sold out), or it no longer exists.
     */
    fun assemble(
        session: ReadSession,
        productOptionToken: Token<PRODUCT_OPTION>,
        retailerTokens: Collection<Token<RETAILER>>,
    ): RestockMessageInput? {
        val option = ProductOptionQueries.findByTokenOrNull(session, productOptionToken)
            ?.takeUnless { it.states.isDeleted }
            ?: return null

        val inventoryKey = OptionInventoryKey(productToken = option.productToken, optionToken = productOptionToken)
        val availableUnits = availableInventoryFetcher
            .getAvailableUnitsInSession(session, setOf(inventoryKey))[inventoryKey]
            ?.takeIf { it.isAvailable }
            ?: return null

        val product = ProductQueries.findByTokenOrNull(session, option.productToken) ?: return null
        val brand = BrandQueries.findByTokenOrNull(session, option.brandToken) ?: return null

        val urlFactory = urlFactoryBuilderProvider.get().build(viewOnTheWeb = true)
        return RestockMessageInput(
            brandName = brand.name,
            productName = product.name,
            productOptionName = option.getUntranslatedName(),
            restockedCount = availableUnits.getQuantityOrNull(),
            waitingRetailers = retailerTokens.map { retailerToken ->
                WaitingRetailer(
                    name = retailerToken.id,
                    adminUrl = urlFactory.adminRetailerPage(retailerToken).toString(),
                )
            },
        )
    }
}
