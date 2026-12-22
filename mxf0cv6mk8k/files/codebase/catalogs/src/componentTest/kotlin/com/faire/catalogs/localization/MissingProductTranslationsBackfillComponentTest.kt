package com.faire.catalogs.localization

import com.faire.address.GeoConstraints.USA_GEOCONSTRAINT
import com.faire.api.isIllegalArgumentException
import com.faire.backfila.client.BackfillConfig
import com.faire.catalogs.CatalogsBuildersComponentTestModule
import com.faire.catalogs.localization.backfill.MissingProductTranslationsBackfill
import com.faire.catalogs.localization.backfill.MissingProductTranslationsBackfill.Parameters
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.proto.data.Product.LifecycleState
import com.faire.proto.data.ProductCustomization
import com.faire.proto.data.ProductCustomizationAdditionalCharge
import com.faire.proto.data.ProductCustomizationAllowedValue
import com.faire.proto.data.ProductCustomizationTypeEnum.CustomizationType
import com.faire.translator.client.entity_listeners.TranslationRequestSuppression
import com.faire.translator.client.jobs.RequestMachineTranslationJob
import com.faire.translator.client.machine_translations.TranslationToRequest
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.TRANSLATIONS)
@MiskTest(startService = false)
internal class MissingProductTranslationsBackfillComponentTest {
    @MiskTestModule
    private val module = CatalogsBuildersComponentTestModule

    @Inject
    private lateinit var backfill: MissingProductTranslationsBackfill

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var transactor: Transactor

    @Test
    fun `requests customization translations`() {
        val productToken = createProductWithListCustomization()

        runBackfill(productToken)

        assertThat(requestedTranslations("product_customizations.field_name.")).isNotEmpty()
    }

    @Test
    fun `requests customization allowed value translations`() {
        val productToken = createProductWithListCustomization()

        runBackfill(productToken)

        assertThat(requestedTranslations("product_customization_allowed_values.value.")).isNotEmpty()
    }

    @Test
    fun `selects only the listed products`() {
        val firstListedProductToken = createProductWithListCustomization()
        val secondListedProductToken = createProductWithListCustomization()
        createProductWithListCustomization()
        val config = backfillConfig("${firstListedProductToken.id}, ${secondListedProductToken.id}")
        backfill.validate(config)

        val selectedProductTokens = transactor.callPrimaryReadOnly { session ->
            backfill.backfillCriteria(session, config).list().map { it.token }
        }

        assertThat(selectedProductTokens).containsExactlyInAnyOrder(firstListedProductToken, secondListedProductToken)
    }

    @Test
    fun `selects every product when product tokens are blank`() {
        val firstProductToken = createProductWithListCustomization()
        val secondProductToken = createProductWithListCustomization()
        backfill.validate(backfillConfig(" "))

        val selectedProductTokens = transactor.callPrimaryReadOnly { session ->
            session.withoutIndexChecking {
                backfill.backfillCriteria(session, backfillConfig(" ")).list().map { it.token }
            }
        }

        assertThat(selectedProductTokens).contains(firstProductToken, secondProductToken)
    }

    @Test
    fun `splits product tokens on commas, spaces and no-break spaces`() {
        assertThat(Parameters("p_a,p_b").splitProductTokens()).containsExactly("p_a", "p_b")
        assertThat(Parameters("p_a p_b").splitProductTokens()).containsExactly("p_a", "p_b")
        assertThat(Parameters("p_a,p_b p_c").splitProductTokens()).containsExactly("p_a", "p_b", "p_c")
        assertThat(Parameters(" p_a, p_b ,,p_c ").splitProductTokens()).containsExactly("p_a", "p_b", "p_c")
        assertThat(Parameters("p_a\u00A0p_b").splitProductTokens()).containsExactly("p_a", "p_b")
    }

    @Test
    fun `splits blank product tokens into an empty list`() {
        assertThat(Parameters("").splitProductTokens()).isEmpty()
        assertThat(Parameters(" , \u00A0").splitProductTokens()).isEmpty()
    }

    @Test
    fun `rejects a run with invalid product tokens`() {
        val brandToken = Token.generate<BRAND>().id

        assertThatThrownBy { backfill.validate(backfillConfig(brandToken)) }
            .isIllegalArgumentException("Invalid product tokens: [$brandToken]")
    }

    private fun createProductWithListCustomization(): Token<PRODUCT> {
        val brand = brandBuilderProvider.get().build()
        val product = TranslationRequestSuppression.runWithoutRequestingTranslations {
            productBuilderProvider.get()
                .addProductCustomization(
                    ProductCustomization(
                        type = CustomizationType.LIST,
                        fieldName = "Color",
                        active = true,
                        allowedValues = listOf(
                            ProductCustomizationAllowedValue(value_ = "Red"),
                            ProductCustomizationAllowedValue(value_ = "Blue"),
                        ),
                        additionalCharges = listOf(
                            ProductCustomizationAdditionalCharge(
                                geoConstraint = USA_GEOCONSTRAINT,
                                additionalCharge = moneyOf(0, USD),
                            ),
                        ),
                    ),
                )
                .setLifecycleState(LifecycleState.PUBLISHED)
                .build(brand)
        }
        jobPublisher.clearJobs<RequestMachineTranslationJob>()
        return product.token!!.toToken()
    }

    private fun runBackfill(productToken: Token<PRODUCT>) {
        backfill.runBatch(keys = listOf(productToken), config = backfillConfig(productToken.id))
    }

    private fun backfillConfig(productTokens: String): BackfillConfig<Parameters> = BackfillConfig(
        parameters = Parameters(productTokens = productTokens),
        parametersMap = mapOf(),
        dryRun = false,
        backfillId = "missing-product-translations-component-test",
    )

    private fun requestedTranslations(fieldIdentifierPrefix: String): List<TranslationToRequest> {
        return jobPublisher.takePublishedJobs<RequestMachineTranslationJob>()
            .flatMap { it.translationsToRequest }
            .filter { it.fieldIdentifier.startsWith(fieldIdentifierPrefix) }
    }
}
