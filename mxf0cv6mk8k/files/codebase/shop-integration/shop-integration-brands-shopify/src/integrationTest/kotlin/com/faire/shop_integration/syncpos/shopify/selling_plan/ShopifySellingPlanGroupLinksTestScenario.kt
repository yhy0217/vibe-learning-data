package com.faire.shop_integration.syncpos.shopify.selling_plan

import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.scenario.TestScenario
import com.faire.scenario.TestScenarioFactory
import com.faire.shop_integration.syncpos.common.ExternalSellingPlanGroupId
import com.faire.shop_integration.syncpos.common.ExternalSellingPlanId
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption
import com.faire.shop_integration.syncpos.common.persistence.PosLinkQueries
import com.faire.shop_integration.syncpos.common.persistence.PosProductFixtures
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import jakarta.inject.Singleton

internal class ShopifySellingPlanGroupLinksTestScenario(
    val groupId: Id<DbShopifySellingPlanGroup>,
    val firstProductId: Id<DbPosProduct>,
    val secondProductId: Id<DbPosProduct>,
    val optionsByExternalId: Map<String, Id<DbPosProductOption>>,
) : TestScenario {
    companion object {
        const val FIRST_OPTION_ID = "201"
        const val SECOND_OPTION_ID = "202"
        const val THIRD_OPTION_ID = "203"
    }

    @Singleton
    class Factory @Inject private constructor(
        private val testerBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>,
        private val transactor: Transactor,
        private val posProductFixtures: PosProductFixtures,
        private val persistor: ShopifySellingPlanGroupPersistor,
    ) : TestScenarioFactory<ShopifySellingPlanGroupLinksTestScenario>() {
        override fun create(): ShopifySellingPlanGroupLinksTestScenario {
            val tester = testerBuilder.get().completeIntegrationOnboarding().buildBrandTester()
            return transactor.callPrimary { session ->
                val dbPosLink = PosLinkQueries.findByToken(session, tester.posLinkToken!!)
                val dbFirstProduct = posProductFixtures.createProduct(session, dbPosLink, "product1")
                val dbSecondProduct = posProductFixtures.createProduct(session, dbPosLink, "product2")
                val optionsByExternalId = listOf(FIRST_OPTION_ID, SECOND_OPTION_ID, THIRD_OPTION_ID).associateWith { externalId ->
                    posProductFixtures.createOption(
                        session = session,
                        dbPosLink = dbPosLink,
                        dbPosProduct = if (externalId == THIRD_OPTION_ID) dbSecondProduct else dbFirstProduct,
                        externalId = externalId,
                    ).id
                }
                val sellingPlanGroupSaveSummary = persistor.saveSellingPlanGroups(
                    session = session,
                    dbPosLink = dbPosLink,
                    groups = listOf(
                        SellingPlanGroupData(
                            externalId = ExternalSellingPlanGroupId("group"),
                            appId = null,
                            name = "Preorder",
                            merchantCode = "preorder",
                            plans = listOf(
                                SellingPlanData(
                                    externalId = ExternalSellingPlanId("plan"),
                                    name = "Plan",
                                    category = null,
                                    fulfillmentTrigger = null,
                                    fulfillmentExactTime = null,
                                ),
                            ),
                        ),
                    ),
                    skipDeletedSellingPlanGroups = false,
                ).single()
                ShopifySellingPlanGroupLinksTestScenario(
                    groupId = sellingPlanGroupSaveSummary.sellingPlanGroupId,
                    firstProductId = dbFirstProduct.id,
                    secondProductId = dbSecondProduct.id,
                    optionsByExternalId = optionsByExternalId,
                )
            }
        }
    }
}
