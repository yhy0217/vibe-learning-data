package com.faire.shop_integration.shopify_sales_channel

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER_POS_LINK
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.localization.LocaleKey
import com.faire.localization.StringTranslator
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.load
import com.faire.persistence.migrations.TestDatabaseResetter
import com.faire.proto.languages.Language
import com.faire.settings.SettingsMutator
import com.faire.settings.ShopIntegrationSetting.SHOPIFY_GRAPHQL_BRAND_GET_PRODUCT_MAX_SUPPORTED_VARIANTS
import com.faire.shop_integration.RetailerPosTypeEnum.RetailerPosType
import com.faire.shop_integration.faire.brand.FaireBrandQueries
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.shopify_sales_channel.ShopifyDbPosProductValidator.Companion.MAX_SUPPORTED_PRODUCT_VARIANTS
import com.faire.shop_integration.syncpos.common.persistence.DbPosLink
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.shop_integration.syncpos.shopify.product.DbShopifyPosProductValidationResults
import com.faire.shop_integration.util.TestSetupHelper
import com.faire.test.shop_integration.TestBrandsShopifyModule
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource
import java.util.stream.Stream

/**
 * Covers [ShopifyProductValidationResourceFeedbackGenerator]'s per-flag message generation and locale handling
 * directly against manually seeded [DbShopifyPosProductValidationResults] rows, instead of a full Shopify-to-Faire
 * catalog import.
 */
@MiskTest(startService = false)
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT)
internal class ShopifyProductValidationResourceFeedbackGeneratorTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var generator: ShopifyProductValidationResourceFeedbackGenerator

    @Inject
    private lateinit var stringTranslator: StringTranslator

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var databaseResetter: TestDatabaseResetter

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var posLinkFactory: DbPosLink.Factory

    @Inject
    private lateinit var brandLinkFactory: DbBrandLink.Factory

    @Inject
    private lateinit var dbShopifyPosProductValidationResultsFactory: DbShopifyPosProductValidationResults.Factory

    private lateinit var posLinkId: Id<DbPosLink>
    private lateinit var posLinkToken: Token<RETAILER_POS_LINK>
    private lateinit var brandToken: Token<BRAND>

    @BeforeEach
    fun setUp() {
        // With startService = false, Misk's service lifecycle (and thus TestMigratorService) never runs, so the
        // schema must be migrated explicitly before any query touches these tables.
        databaseResetter.resetDatabase()
        linkBrandWithCurrency(CurrencyUnit.EUR)
    }

    @Test
    fun `generates no messages when every validation flag is false`() {
        val posProductId = seedProductWithValidationResults()

        assertThat(generate(posProductId)).isEmpty()
    }

    @Test
    fun `generates a missing images message when productImageMissing is true`() {
        val posProductId = seedProductWithValidationResults(productImageMissing = true)

        assertThat(generate(posProductId)).containsExactly(
            "Needs at least 1 image.",
        )
    }

    @Test
    fun `generates a missing prices message when productOptionPricesMissing is true`() {
        val posProductId = seedProductWithValidationResults(productOptionPricesMissing = true)

        assertThat(generate(posProductId)).containsExactly(
            "All product variants must have positive prices.",
        )
    }

    @Test
    fun `generates a missing prices message when productOptionsHaveNonPositivePrices is true`() {
        val posProductId = seedProductWithValidationResults(productOptionsHaveNonPositivePrices = true)

        assertThat(generate(posProductId)).containsExactly(
            "All product variants must have positive prices.",
        )
    }

    @Test
    fun `generates a currency mismatch message with the brand currency when the brand currency is not USD`() {
        val posProductId = seedProductWithValidationResults(productOptionPricesMismatchBrandCurrency = true)

        assertThat(generate(posProductId)).containsExactly(
            "All product variants must have a price in USD or EUR.",
        )
    }

    @Test
    fun `generates a USD-store currency mismatch message when the brand currency is USD`() {
        linkBrandWithCurrency(CurrencyUnit.USD)
        val posProductId = seedProductWithValidationResults(productOptionPricesMismatchBrandCurrency = true)

        assertThat(generate(posProductId)).containsExactly(
            "All product variants must have a price in USD.",
        )
    }

    @Test
    fun `generates a too-many-variants message when productHasMoreThanThreeVariants is true`() {
        val posProductId = seedProductWithValidationResults(productHasMoreThanThreeVariants = true)

        assertThat(generate(posProductId)).containsExactly(
            "Cannot have more than $MAX_SUPPORTED_PRODUCT_VARIANTS product options.",
        )
    }

    @Test
    fun `generates a too-many-options message using the configured max when productHasMoreThanMaxSupportedOptions is true`() {
        val maxSupportedVariants = 7
        settingsMutator.writeSingleValue(SHOPIFY_GRAPHQL_BRAND_GET_PRODUCT_MAX_SUPPORTED_VARIANTS, maxSupportedVariants)
        val posProductId = seedProductWithValidationResults(productHasMoreThanMaxSupportedOptions = true)

        assertThat(generate(posProductId)).containsExactly(
            "Cannot have more than $maxSupportedVariants product variants.",
        )
    }

    @Test
    fun `combines every applicable message into a single list`() {
        val posProductId = seedProductWithValidationResults(
            productImageMissing = true,
            productOptionPricesMismatchBrandCurrency = true,
        )

        assertThat(generate(posProductId)).containsExactly(
            "Needs at least 1 image.",
            "All product variants must have a price in USD or EUR.",
        )
    }

    @ParameterizedTest
    @MethodSource("localeAndLanguage")
    fun `translates messages according to the pos link locale`(locale: String, language: Language) {
        setPosLinkShopLocale(locale)
        val posProductId = seedProductWithValidationResults(productImageMissing = true)
        val localeKey = LocaleKey(country = null, language = language)

        assertThat(generate(posProductId)).containsExactly(
            stringTranslator.get(localeKey, "retailers_pos.shopify_product_feedback.missing_images"),
        )
    }

    private fun generate(posProductId: Id<DbPosProduct>): List<String> {
        return generator.generate(posLinkToken, posProductId)
    }

    private fun linkBrandWithCurrency(brandCurrency: CurrencyUnit) {
        brandToken = Token.generate()
        testSetupHelper.createBrand(brandToken = brandToken, shopCurrency = brandCurrency)

        transactor.callPrimary { session ->
            val dbPosLink = posLinkFactory.create(session, posType = RetailerPosType.SHOPIFY, linkingData = null)
            brandLinkFactory.create(
                session = session,
                dbPosLink = dbPosLink,
                dbFaireBrand = FaireBrandQueries.findByToken(session, brandToken),
                importProductsToFaireAsPublished = false,
            )

            posLinkId = dbPosLink.id
            posLinkToken = dbPosLink.token
        }
    }

    private fun setPosLinkShopLocale(locale: String) {
        transactor.callPrimary { session ->
            val dbPosLink = session.load(posLinkId)
            dbPosLink.shopLocale = locale
            session.update(dbPosLink)
        }
    }

    private fun seedProductWithValidationResults(
        productImageMissing: Boolean = false,
        productOptionPricesMissing: Boolean = false,
        productOptionsHaveNonPositivePrices: Boolean = false,
        productOptionPricesMismatchBrandCurrency: Boolean = false,
        productHasMoreThanThreeVariants: Boolean = false,
        productHasMoreThanMaxSupportedOptions: Boolean = false,
    ): Id<DbPosProduct> {
        return transactor.callPrimary { session ->
            val dbPosLink = session.load(posLinkId)
            val dbPosProduct = DbPosProduct(dbPosLink, Token.generate<RETAILER_POS_LINK>().id).apply {
                external_updated_at = clock.currentInstant()
                transientJson = "{}"
            }
            session.save(dbPosProduct)

            dbShopifyPosProductValidationResultsFactory.create(
                session = session,
                dbPosProduct = dbPosProduct,
                productImageMissing = productImageMissing,
                productOptionPricesMissing = productOptionPricesMissing,
                productOptionsHaveNonPositivePrices = productOptionsHaveNonPositivePrices,
                productOptionPricesMismatchBrandCurrency = productOptionPricesMismatchBrandCurrency,
                productHasMoreThanThreeOptions = productHasMoreThanThreeVariants,
                productHasMoreThanMaxSupportedVariants = productHasMoreThanMaxSupportedOptions,
            )

            dbPosProduct.id
        }
    }

    companion object {
        @JvmStatic
        fun localeAndLanguage(): Stream<Arguments> {
            return Stream.of(
                Arguments.of("en", Language.ENG),
                Arguments.of("fr", Language.FRA),
            )
        }
    }
}
