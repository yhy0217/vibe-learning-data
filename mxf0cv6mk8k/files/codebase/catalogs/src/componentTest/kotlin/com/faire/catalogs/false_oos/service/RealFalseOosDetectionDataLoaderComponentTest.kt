package com.faire.catalogs.false_oos.service

import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.false_oos.persistence.entities.DbFalseOosProductOptionExclusion
import com.faire.catalogs.false_oos.persistence.entities.FalseOosExclusionReason
import com.faire.catalogs.persistence.entities.DbCatalogProductDormantStatus
import com.faire.catalogs.persistence.entities.DbCatalogProductOptionGmv
import com.faire.catalogs.persistence.prepack.entities.DbCatalogProductPrepackSettings
import com.faire.catalogs.persistence.queries.ProductOptionQueries
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.dataimport.ImportedEntityWriteEnforcer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private object RealFalseOosDetectionDataLoaderComponentTestModule : KAbstractModule() {
    override fun configure() {
        install(TestCatalogsAppModule)
    }
}

private const val OOS_PRODUCT_NAME = "OOS Option"
private const val IN_STOCK_PRODUCT_NAME = "In Stock Option"
private const val NO_GMV_PRODUCT_NAME = "OOS, no GMV"
private const val KEPT_PRODUCT_NAME = "Kept"
private const val EXCLUDED_PRODUCT_NAME = "Excluded"
private const val EXPIRED_PRODUCT_NAME = "Expired Exclusion"
private const val PREPACK_PRODUCT_NAME = "Prepack"
private const val DORMANT_PRODUCT_NAME = "Dormant"
private const val NOT_DORMANT_PRODUCT_NAME = "Not dormant"
private const val TEST_GMV_VALUE = 250.0
private const val EXCLUSION_CADENCE_DAYS = 30

/**
 * Expected hydrated `caseSize` for options created via the default [ProductBuilder]: the builder
 * seeds `unitMultiplier = 6L` and `minOrderQuantity` defaults to `null` (treated as `0` by the
 * orderability data), so `minimumInStockLevel = maxOf(1L, 6L, 0L) = 6L`.
 */
private const val DEFAULT_BUILDER_CASE_SIZE = 6L

@MiskTest(startService = false)
@TagProductArea(ProductArea.PRODUCT_PURCHASABILITY)
internal class RealFalseOosDetectionDataLoaderComponentTest {
    @MiskTestModule
    private val module = RealFalseOosDetectionDataLoaderComponentTestModule

    @Inject
    private lateinit var dbPrepackSettingsFactory: DbCatalogProductPrepackSettings.Factory

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var dataLoader: RealFalseOosDetectionDataLoader

    @Inject
    private lateinit var importedEntityWriteEnforcer: ImportedEntityWriteEnforcer

    private lateinit var brand: BrandEvent

    @BeforeEach
    fun setUp() {
        brand = brandBuilderProvider.get().build()
    }

    @Test
    fun `returns OOS options for the brand with hydrated GMV and caseSize`() {
        val oosOption = createOption(OOS_PRODUCT_NAME)
        val inStockOption = createOption(IN_STOCK_PRODUCT_NAME)
        pauseSalesForOption(oosOption.productOptionToken)
        setGmvFor(oosOption.productOptionToken, gmv = TEST_GMV_VALUE)

        val result = dataLoader.findOosProductsForBrand(brand.token, excludeDormant = false)

        assertThat(result).hasSize(1)
        with(result.single()) {
            assertThat(productOptionToken).isEqualTo(oosOption.productOptionToken)
            assertThat(productName).isEqualTo(OOS_PRODUCT_NAME)
            assertThat(last180DGmv).isEqualTo(TEST_GMV_VALUE)
            assertThat(caseSize).isEqualTo(DEFAULT_BUILDER_CASE_SIZE)
        }
        assertThat(result.map { it.productOptionToken }).doesNotContain(inStockOption.productOptionToken)
    }

    @Test
    fun `defaults last180DGmv to zero when no GMV row exists`() {
        val oosOption = createOption(NO_GMV_PRODUCT_NAME)
        pauseSalesForOption(oosOption.productOptionToken)

        val result = dataLoader.findOosProductsForBrand(brand.token, excludeDormant = false)

        assertThat(result).hasSize(1)
        assertThat(result.single().last180DGmv).isEqualTo(0.0)
    }

    @Test
    fun `filters out options that the brand has actively excluded`() {
        val keptOption = createOption(KEPT_PRODUCT_NAME)
        val excludedOption = createOption(EXCLUDED_PRODUCT_NAME)
        pauseSalesForOption(keptOption.productOptionToken)
        pauseSalesForOption(excludedOption.productOptionToken)
        insertActiveExclusion(excludedOption.productOptionToken)

        val result = dataLoader.findOosProductsForBrand(brand.token, excludeDormant = false)

        assertThat(result.map { it.productOptionToken }).containsExactly(keptOption.productOptionToken)
    }

    @Test
    fun `resurfaces options whose exclusion cadence has elapsed`() {
        val expiredOption = createOption(EXPIRED_PRODUCT_NAME)
        pauseSalesForOption(expiredOption.productOptionToken)
        insertExpiredExclusion(expiredOption.productOptionToken)

        val result = dataLoader.findOosProductsForBrand(brand.token, excludeDormant = false)

        assertThat(result.map { it.productOptionToken }).containsExactly(expiredOption.productOptionToken)
    }

    @Test
    fun `filters out case-pack products with prepack settings`() {
        val regularOption = createOption(OOS_PRODUCT_NAME)
        val prepackOption = createOption(PREPACK_PRODUCT_NAME)
        pauseSalesForOption(regularOption.productOptionToken)
        pauseSalesForOption(prepackOption.productOptionToken)
        insertPrepackSettings(prepackOption.productToken)

        val result = dataLoader.findOosProductsForBrand(brand.token, excludeDormant = false)

        assertThat(result.map { it.productOptionToken })
            .containsExactly(regularOption.productOptionToken)
    }

    @Test
    fun `returns empty list when the brand has no OOS options`() {
        createOption(IN_STOCK_PRODUCT_NAME)

        val result = dataLoader.findOosProductsForBrand(brand.token, excludeDormant = false)

        assertThat(result).isEmpty()
    }

    @Test
    fun `excluding dormant drops only options whose product is dormant-eligible`() {
        val dormantOption = createOption(DORMANT_PRODUCT_NAME)
        val notDormantOption = createOption(NOT_DORMANT_PRODUCT_NAME)
        val withoutRowOption = createOption(OOS_PRODUCT_NAME)
        listOf(dormantOption, notDormantOption, withoutRowOption).forEach { pauseSalesForOption(it.productOptionToken) }
        saveDormantStatus(dormantOption.productToken, isDormantEligible = true)
        saveDormantStatus(notDormantOption.productToken, isDormantEligible = false)

        val excluded = dataLoader.findOosProductsForBrand(brand.token, excludeDormant = true)
        val included = dataLoader.findOosProductsForBrand(brand.token, excludeDormant = false)

        assertThat(excluded.map { it.productOptionToken }).containsExactlyInAnyOrder(
            notDormantOption.productOptionToken,
            withoutRowOption.productOptionToken,
        )
        assertThat(included.map { it.productOptionToken }).containsExactlyInAnyOrder(
            dormantOption.productOptionToken,
            notDormantOption.productOptionToken,
            withoutRowOption.productOptionToken,
        )
    }

    private fun saveDormantStatus(productToken: Token<PRODUCT>, isDormantEligible: Boolean) {
        importedEntityWriteEnforcer.allowImportedEntityWrites {
            transactor.callPrimary { session ->
                session.save(
                    DbCatalogProductDormantStatus(
                        productToken = productToken,
                        isDormantEligible = isDormantEligible,
                        computedAt = clock.currentDateTime(),
                    ),
                )
            }
        }
    }

    private fun createOption(productName: String): OptionInfo {
        val product = productBuilderProvider.get()
            .setName(productName)
            .build(brand)
        return OptionInfo(
            productToken = product.token!!.toToken(),
            productOptionToken = product.options[0].token!!.toToken(),
        )
    }

    private fun pauseSalesForOption(optionToken: Token<PRODUCT_OPTION>) {
        transactor.callPrimary { session ->
            val dbOption = ProductOptionQueries.findByToken(session, optionToken)
            dbOption.states.setSalesPaused(clock, backorderedDate = null)
            dbOption.setAvailability(false)
            session.update(dbOption)
        }
    }

    private fun setGmvFor(optionToken: Token<PRODUCT_OPTION>, gmv: Double) {
        transactor.callPrimary { session ->
            session.save(
                DbCatalogProductOptionGmv(
                    productOptionToken = optionToken,
                    last180DGmv = gmv,
                ),
            )
        }
    }

    private fun insertActiveExclusion(optionToken: Token<PRODUCT_OPTION>) {
        transactor.callPrimary { session ->
            session.save(
                DbFalseOosProductOptionExclusion.create(
                    brandToken = brand.token,
                    productOptionToken = optionToken,
                    now = clock.currentDateTime(),
                    reason = FalseOosExclusionReason.OUT_OF_STOCK,
                    reasonText = null,
                    lastExcludedAt = clock.currentDateTime().plusDays(EXCLUSION_CADENCE_DAYS),
                ),
            )
        }
    }

    /**
     * Insert an exclusion whose cadence window has already elapsed: `firstExcludedAt` 60d ago,
     * `lastExcludedAt` 30d ago (the original `NOW + 30d` cadence has now expired), and we are well
     * within the 1-year permanent-suppression boundary. Such a row should NOT hide the option.
     */
    private fun insertExpiredExclusion(optionToken: Token<PRODUCT_OPTION>) {
        transactor.callPrimary { session ->
            val sixtyDaysAgo = clock.currentDateTime().minusDays(2 * EXCLUSION_CADENCE_DAYS)
            session.save(
                DbFalseOosProductOptionExclusion.create(
                    brandToken = brand.token,
                    productOptionToken = optionToken,
                    now = sixtyDaysAgo,
                    reason = FalseOosExclusionReason.OUT_OF_STOCK,
                    reasonText = null,
                    lastExcludedAt = sixtyDaysAgo.plusDays(EXCLUSION_CADENCE_DAYS),
                ),
            )
        }
    }

    private fun insertPrepackSettings(productToken: Token<PRODUCT>) {
        transactor.callPrimary { session ->
            dbPrepackSettingsFactory.create(
                session = session,
                productToken = productToken,
                enableOpenSizingForUnpublishedPrePacks = false,
            )
        }
    }

    private data class OptionInfo(
        val productToken: Token<PRODUCT>,
        val productOptionToken: Token<PRODUCT_OPTION>,
    )
}
