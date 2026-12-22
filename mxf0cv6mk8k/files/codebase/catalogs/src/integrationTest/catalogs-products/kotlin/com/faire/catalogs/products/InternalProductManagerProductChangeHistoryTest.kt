package com.faire.catalogs.products

import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.product_change_history.getProductChangeHistorySummary
import com.faire.catalogs.products.actions.shop_integration.updateProductPrices
import com.faire.catalogs.proto.CatalogsRPCServiceClient
import com.faire.catalogs.proto.InternalUpdateProductOptionPricesRequest.InternalProductOptionPricesUpdate
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.product.ProductBuilder
import com.faire.proto.data.FaireAutomatedUpdateSource.AutomatedUpdateSourceType.SHOPIFY
import com.faire.proto.data.ProductFieldChange.ChangeOperation.MODIFIED
import com.faire.proto.data.ProductFieldChange.FieldType.WHOLESALE_PRICE
import com.faire.retailers.internal_service.InternalProductOption
import com.faire.test.RunJobs
import com.google.inject.Provider
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCT_CHANGE_HISTORY)
internal class InternalProductManagerProductChangeHistoryTest {
    @MiskTestModule
    private val module = Modules.combine(
        TestCatalogsAppModule,
        CatalogsRPCServiceClientTestModule,
    )

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var catalogsRPCServiceClient: CatalogsRPCServiceClient

    private lateinit var brandUser: BrandUserTester
    private lateinit var brand: BrandEvent

    @BeforeEach
    fun setUp() {
        brand = brandBuilderProvider.get().build()
        brandUser = brandUserTesterFactory.signUp(brand)
    }

    @RunJobs
    @Test
    fun `internal in-session update persists Product Change History source attribution`() {
        val product = productBuilderProvider.get().build(brand)
        val productToken = product.token!!.toToken<PRODUCT>()
        val productOptionToken = product.options.single().token!!

        catalogsRPCServiceClient.updateProductPrices(
            productToken = productToken,
            optionPrices = mapOf(
                productOptionToken to InternalProductOptionPricesUpdate(
                    prices = listOf(
                        InternalProductOption.Price(
                            wholesalePrice = moneyOf(5_00L, currencyCode = "USD"),
                            retailPrice = moneyOf(10_00L, currencyCode = "USD"),
                        ),
                    ),
                ),
            ),
        )

        val response = brandUser.getProductChangeHistorySummary(productToken = productToken)
        val priceUpdateVersion = response.changeVersions.single { version ->
            version.fieldChanges.any { fieldChange ->
                fieldChange.operation == MODIFIED && fieldChange.fieldType == WHOLESALE_PRICE
            }
        }

        val actor = requireNotNull(priceUpdateVersion.actor) {
            "Expected internal update Product Change History version to include a source-derived actor"
        }
        val automatedSource = requireNotNull(actor.faireAutomatedUpdateSource) {
            "Expected SHOP_INTEGRATION_SOURCE to be exposed as an automated Shopify source"
        }
        assertThat(automatedSource.type).isEqualTo(SHOPIFY)
        assertThat(automatedSource.displayName).isEqualTo("Shopify Sales Channel")
    }
}
