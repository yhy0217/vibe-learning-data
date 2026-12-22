package com.faire.layout.retailers

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.RETAILER_BOARD
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionDataProvider
import com.faire.layout.persistence.RetailerBoardQueries
import com.faire.persistence.Transactor
import com.faire.retailers.boards.SavedProductsSettings.SAVED_PRODUCTS_XP2_260923
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class LayoutRetailerBoardDataLoader @Inject constructor(
    private val transactor: Transactor,
    private val settings: Settings,
    private val sessionDataProvider: SessionDataProvider,
) : RetailerBoardDataLoader {
    override fun generateBoardsPerProducts(
        productTokens: List<Token<PRODUCT>>,
        retailerToken: Token<RETAILER>,
    ): Map<Token<PRODUCT>, List<Token<RETAILER_BOARD>>> {
        val boardTokensByProductToken = transactor.callReplicaReadOnly { session ->
            RetailerBoardQueries.generateBoardsPerProductsFromSavedProducts(session, productTokens, retailerToken)
        }
        return productTokens.associateWith { boardTokensByProductToken[it] ?: listOf() }
    }

    override fun generateProductBoardTokens(
        productTokens: List<Token<PRODUCT>>,
        retailerToken: Token<RETAILER>,
    ): Map<Token<PRODUCT>, ProductBoardMembership> {
        if (productTokens.isEmpty()) return mapOf()
        val retailerSessionData = RetailerSessionData.fromSessionData(sessionDataProvider.get())
        val includeSavedProducts = retailerSessionData != null &&
            settings.get(retailerSessionData, SAVED_PRODUCTS_XP2_260923)
        return transactor.callReplicaReadOnly { session ->
            val boardTokensByProductToken = RetailerBoardQueries.generateBoardsPerProductsFromSavedProducts(
                session,
                productTokens,
                retailerToken,
            )
            val productsWithoutBoards = productTokens.filter { boardTokensByProductToken[it].isNullOrEmpty() }
            val savedProductTokens = if (includeSavedProducts && productsWithoutBoards.isNotEmpty()) {
                RetailerBoardQueries.findSavedProductTokens(session, productsWithoutBoards, retailerToken)
            } else {
                setOf()
            }
            productTokens.associateWith { productToken ->
                val boardTokens = boardTokensByProductToken[productToken] ?: listOf()
                ProductBoardMembership(
                    boardTokens = boardTokens,
                    isSaved = boardTokens.isNotEmpty() || productToken in savedProductTokens,
                )
            }
        }
    }
}
