package com.faire.product_detail_page.producers

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.layout.persistence.ProductsQueries
import com.faire.layout.persistence.RetailerBoardQueries
import com.faire.layout.persistence.RetailerQueries
import com.faire.layout.retailers.ProductBoardMembership
import com.faire.persistence.Transactor
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.retailers.boards.SavedProductsSettings.SAVED_PRODUCTS_XP2_260923
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class ProductBoardTokensProducer @Inject constructor(
    private val transactor: Transactor,
    private val settings: Settings,
) : Producer {
    @Produces
    fun produces(productToken: Token<PRODUCT>, sessionData: SessionData?): ProductBoardMembership {
        val retailerSessionData = RetailerSessionData.fromSessionData(sessionData)
            ?: return ProductBoardMembership()
        val retailerToken = retailerSessionData.retailerToken
        val includeSavedProducts = settings.get(retailerSessionData, SAVED_PRODUCTS_XP2_260923)

        return transactor.callReplicaReadOnly { session ->
            if (!ProductsQueries.existsWithToken(session, productToken)) {
                return@callReplicaReadOnly ProductBoardMembership()
            }
            if (!RetailerQueries.existsWithToken(session, retailerToken)) {
                return@callReplicaReadOnly ProductBoardMembership()
            }
            val boardsPerProduct = RetailerBoardQueries.generateBoardsPerProductsFromSavedProducts(
                session,
                listOf(productToken),
                retailerToken,
            )
            val boardTokens = boardsPerProduct[productToken] ?: listOf()
            val isSavedWithoutCollection = includeSavedProducts &&
                boardTokens.isEmpty() &&
                productToken in RetailerBoardQueries.findSavedProductTokens(
                    session = session,
                    productTokens = listOf(productToken),
                    retailerToken = retailerToken,
                )
            ProductBoardMembership(
                boardTokens = boardTokens,
                isSaved = boardTokens.isNotEmpty() || isSavedWithoutCollection,
            )
        }
    }
}
