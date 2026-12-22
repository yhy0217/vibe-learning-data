package com.faire.layout.retailer_assistant

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.layout.persistence.AdminDelistedProductQueries
import com.faire.persistence.Transactor
import com.faire.product_detail_page.ProductPageStateQueries
import com.faire.proto.data.LayoutProduct
import com.faire.proto.data.ProductLeadTimeConfig
import com.faire.proto.data.ProductOrderabilityCounts
import com.faire.proto.data.ProductPrepackSettings
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class RetailerAssistantProductStateLoader @Inject constructor(
    private val transactor: Transactor,
) {
    fun load(products: Collection<LayoutProduct>): ProductState {
        if (products.isEmpty()) {
            return ProductState(
                delistedProductTokens = setOf(),
                orderabilityCountsByProductToken = mapOf(),
                prepackSettingsByProductToken = mapOf(),
                leadTimeOverridesByProductToken = mapOf(),
            )
        }

        val productTokens = products.mapToSet { it.token!!.toToken<PRODUCT>() }

        return transactor.callReplicaReadOnly { session ->
            ProductState(
                delistedProductTokens = AdminDelistedProductQueries.findDelistedProductTokens(session, productTokens),
                orderabilityCountsByProductToken = ProductPageStateQueries.findOrderabilityCounts(
                    session,
                    productTokens,
                ),
                prepackSettingsByProductToken = ProductPageStateQueries.findPrepackSettings(session, productTokens),
                leadTimeOverridesByProductToken = ProductPageStateQueries.findLeadTimeOverrides(session, productTokens),
            )
        }
    }

    data class ProductState(
        val delistedProductTokens: Set<Token<PRODUCT>>,
        val orderabilityCountsByProductToken: Map<Token<PRODUCT>, ProductOrderabilityCounts>,
        val prepackSettingsByProductToken: Map<Token<PRODUCT>, ProductPrepackSettings>,
        val leadTimeOverridesByProductToken: Map<Token<PRODUCT>, ProductLeadTimeConfig>,
    )
}
