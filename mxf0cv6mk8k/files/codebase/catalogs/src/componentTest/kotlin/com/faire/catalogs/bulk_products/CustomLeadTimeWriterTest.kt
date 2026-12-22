package com.faire.catalogs.bulk_products

import com.faire.api.ApiException.Companion.badRequest
import com.faire.catalogs.bulk_products.errors.service.SharedErrorKeyOverride
import com.faire.catalogs.bulk_products.service.ActionScopedManuallySetBrandTokenForBulkUploadProvider
import com.faire.catalogs.bulk_products.service.CustomLeadTimeRange
import com.faire.catalogs.bulk_products.service.CustomLeadTimeWriter
import com.faire.catalogs.bulk_products.service.ManuallySetBrandTokenForBulkUpload
import com.faire.catalogs.bulk_products.service.ProductOrOptionData
import com.faire.catalogs.bulk_products.service.ProductOrOptionDataParser
import com.faire.catalogs.bulk_products.service.ProductOrOptionDataRow
import com.faire.catalogs.products.api.ProductLeadTimeUpdater
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.localization.SeededLocaleKeyModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.localization.NoopStringTranslatorModule
import com.faire.localization.StringTranslator
import com.faire.persistence.FakeMysqlModule
import com.faire.product.exceptions.ProductValidationException
import com.faire.product.exceptions.ProductValidationException.Type.CUSTOM_LEAD_TIME_NOT_ENABLED
import com.faire.product.exceptions.ProductValidationException.Type.CUSTOM_LEAD_TIME_REQUIRES_ACTIVE_CUSTOMIZATIONS
import com.faire.proto.data.BulkProductImportIssue.Code.CATALOGS_VALIDATION
import com.faire.proto.data.Product
import com.faire.settings.TestSettingsMementoModule
import com.faire.test.FaireTestRule
import com.google.inject.TypeLiteral
import jakarta.inject.Inject
import misk.scope.ActionScoped
import misk.scope.ActionScopedProviderModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.util.Optional

private const val DEBUG_ONLY_REJECTION_MESSAGE = "Product not found: p_abc"
private const val ROW_INDEX = 0
private const val SINGLE_ROW_OPTION_KEY = ""
private const val CUSTOM_LEAD_TIME_NOT_SAVED_KEY = "xlsx_bulk_uploader.error.custom_lead_time_not_saved"
private const val CUSTOM_LEAD_TIME_NOT_SAVED_UNKNOWN_REASON_KEY =
    "xlsx_bulk_uploader.error.custom_lead_time_not_saved_unknown_reason"

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class CustomLeadTimeWriterTest {
    @get:Rule
    val rule: FaireTestRule = FaireTestRule.Builder()
        .extraModules(
            FakeMysqlModule,
            TestSettingsMementoModule,
            SeededLocaleKeyModule,
            NoopStringTranslatorModule,
            object : KAbstractModule() {
                override fun configure() {
                    bind<ProductLeadTimeUpdater>().to<FakeProductLeadTimeUpdater>()
                    bind(object : TypeLiteral<ActionScoped<@JvmSuppressWildcards Optional<Token<BRAND>>>>() {})
                        .toInstance(ActionScoped.of(Optional.empty()))
                    install(
                        object : ActionScopedProviderModule() {
                            override fun configureProviders() {
                                bindProvider(
                                    type = object : TypeLiteral<Optional<ManuallySetBrandTokenForBulkUpload>>() {},
                                    providerType = ActionScopedManuallySetBrandTokenForBulkUploadProvider::class,
                                )
                            }
                        },
                    )
                }
            },
        )
        .build()

    @Inject
    private lateinit var writer: CustomLeadTimeWriter

    @Inject
    private lateinit var stringTranslator: StringTranslator

    @Inject
    private lateinit var productLeadTimeUpdater: FakeProductLeadTimeUpdater

    private val importLogger = RecordingImportLogger()
    private val brandToken = Token.generate<BRAND>()

    @Before
    fun resetProductLeadTimeUpdater() {
        productLeadTimeUpdater.reset()
    }

    @Test
    fun `sets the custom lead time on a product without one and returns the changed row`() {
        val productToken = seedProduct()

        val (_, changedRows) = write(productToken, customLeadTimeRange = CustomLeadTimeRange.EIGHT_TO_TEN_DAYS)

        assertThat(changedRows).containsExactly(ROW_INDEX)
        with(takeLeadTimeRequests().single()) {
            assertThat(this.productToken).isEqualTo(productToken)
            assertThat(leadTimeConfig).isEqualTo(CustomLeadTimeRange.EIGHT_TO_TEN_DAYS.toLeadTimeConfig())
        }
        with(productLeadTimeUpdater.productLeadTimeOrNull(productToken)!!) {
            assertThat(lowerBoundLeadTimeDays).isEqualTo(8L)
            assertThat(upperBoundLeadTimeDays).isEqualTo(10L)
        }
        assertThat(importLogger.rowErrors).isEmpty()
    }

    @Test
    fun `changes an existing custom lead time override`() {
        val productToken = seedProduct(existingLeadTime = CustomLeadTimeRange.EIGHT_TO_TEN_DAYS)

        write(
            productToken,
            customLeadTimeRange = CustomLeadTimeRange.NINETY_PLUS_DAYS,
            existingCustomLeadTimeRange = CustomLeadTimeRange.EIGHT_TO_TEN_DAYS,
        )

        assertThat(takeLeadTimeRequests().single().leadTimeConfig)
            .isEqualTo(CustomLeadTimeRange.NINETY_PLUS_DAYS.toLeadTimeConfig())
        with(productLeadTimeUpdater.productLeadTimeOrNull(productToken)!!) {
            assertThat(lowerBoundLeadTimeDays).isEqualTo(90L)
            assertThat(upperBoundLeadTimeDays).isEqualTo(120L)
        }
    }

    @Test
    fun `clears the custom lead time override when the sheet has no value`() {
        val productToken = seedProduct(existingLeadTime = CustomLeadTimeRange.EIGHT_TO_TEN_DAYS)

        write(
            productToken,
            customLeadTimeRange = null,
            existingCustomLeadTimeRange = CustomLeadTimeRange.EIGHT_TO_TEN_DAYS,
        )

        assertThat(takeLeadTimeRequests().single().leadTimeConfig).isNull()
        assertThat(productLeadTimeUpdater.productLeadTimeOrNull(productToken)!!.deleted).isTrue()
    }

    @Test
    fun `does not call the lead time service when the sheet matches the existing override`() {
        val productToken = seedProduct(existingLeadTime = CustomLeadTimeRange.EIGHT_TO_TEN_DAYS)

        val (_, changedRows) = write(
            productToken,
            customLeadTimeRange = CustomLeadTimeRange.EIGHT_TO_TEN_DAYS,
            existingCustomLeadTimeRange = CustomLeadTimeRange.EIGHT_TO_TEN_DAYS,
        )

        assertThat(changedRows).isEmpty()
        assertThat(takeLeadTimeRequests()).isEmpty()
        assertThat(importLogger.rowErrors).isEmpty()
    }

    @Test
    fun `logs a row error with the localized reason when the write is rejected by product validation`() {
        val productToken = seedProduct()
        productLeadTimeUpdater.throwException {
            ProductValidationException(CUSTOM_LEAD_TIME_REQUIRES_ACTIVE_CUSTOMIZATIONS)
        }

        val (row, changedRows) = write(productToken, customLeadTimeRange = CustomLeadTimeRange.NINETY_PLUS_DAYS)

        assertThat(changedRows).isEmpty()
        val reasonKey = SharedErrorKeyOverride.CUSTOM_LEAD_TIME_REQUIRES_ACTIVE_CUSTOMIZATIONS.bulkKey
        val (loggedRows, error) = importLogger.rowErrors.single()
        assertThat(loggedRows).containsExactly(row)
        with(error) {
            assertThat(englishMessage).isEqualTo("$CUSTOM_LEAD_TIME_NOT_SAVED_KEY:reason=$reasonKey")
            assertThat(localizedMessage).isEqualTo(
                stringTranslator.get(CUSTOM_LEAD_TIME_NOT_SAVED_KEY, mapOf("reason" to stringTranslator.get(reasonKey))),
            )
            assertThat(key).isEqualTo(CUSTOM_LEAD_TIME_NOT_SAVED_KEY)
            assertThat(code).isEqualTo(CATALOGS_VALIDATION)
        }
        assertThat(importLogger.rowErrorThrowables).isEmpty()
        assertThat(productLeadTimeUpdater.productLeadTimeOrNull(productToken)).isNull()
    }

    @Test
    fun `logs the unknown reason error when custom lead time is not enabled for the brand`() {
        val productToken = seedProduct()
        productLeadTimeUpdater.throwException {
            ProductValidationException(CUSTOM_LEAD_TIME_NOT_ENABLED)
        }

        val (row, changedRows) = write(productToken, customLeadTimeRange = CustomLeadTimeRange.NINETY_PLUS_DAYS)

        assertThat(changedRows).isEmpty()
        val (loggedRows, error) = importLogger.rowErrors.single()
        assertThat(loggedRows).containsExactly(row)
        with(error) {
            assertThat(englishMessage).isEqualTo(CUSTOM_LEAD_TIME_NOT_SAVED_UNKNOWN_REASON_KEY)
            assertThat(key).isEqualTo(CUSTOM_LEAD_TIME_NOT_SAVED_UNKNOWN_REASON_KEY)
            assertThat(code).isEqualTo(CATALOGS_VALIDATION)
        }
        assertThat(productLeadTimeUpdater.productLeadTimeOrNull(productToken)).isNull()
    }

    @Test
    fun `logs a row error without the reason when the rejection carries only debug text`() {
        val productToken = seedProduct()
        productLeadTimeUpdater.throwException { badRequest(DEBUG_ONLY_REJECTION_MESSAGE) }

        val (row, changedRows) = write(productToken, customLeadTimeRange = CustomLeadTimeRange.NINETY_PLUS_DAYS)

        assertThat(changedRows).isEmpty()
        val (loggedRows, error) = importLogger.rowErrors.single()
        assertThat(loggedRows).containsExactly(row)
        with(error) {
            assertThat(englishMessage).isEqualTo(CUSTOM_LEAD_TIME_NOT_SAVED_UNKNOWN_REASON_KEY)
            assertThat(englishMessage).doesNotContain(DEBUG_ONLY_REJECTION_MESSAGE)
            assertThat(localizedMessage).doesNotContain(DEBUG_ONLY_REJECTION_MESSAGE)
            assertThat(key).isEqualTo(CUSTOM_LEAD_TIME_NOT_SAVED_UNKNOWN_REASON_KEY)
            assertThat(code).isEqualTo(CATALOGS_VALIDATION)
        }
        assertThat(importLogger.rowErrorThrowables).isEmpty()
        assertThat(productLeadTimeUpdater.productLeadTimeOrNull(productToken)).isNull()
    }

    private fun seedProduct(existingLeadTime: CustomLeadTimeRange? = null): Token<PRODUCT> {
        val productToken = Token.generate<PRODUCT>()
        if (existingLeadTime != null) {
            productLeadTimeUpdater.seed(
                productToken = productToken,
                lowerBoundLeadTimeDays = existingLeadTime.lowerBoundDays.toLong(),
                upperBoundLeadTimeDays = existingLeadTime.upperBoundDays.toLong(),
            )
        }
        return productToken
    }

    private fun write(
        productToken: Token<PRODUCT>,
        customLeadTimeRange: CustomLeadTimeRange?,
        existingCustomLeadTimeRange: CustomLeadTimeRange? = null,
    ): Pair<ProductOrOptionDataRow, Set<Int>> {
        val product = Product(token = productToken.id, brandToken = brandToken.id)
        val row = ProductOrOptionDataRow(
            rowNumber = ROW_INDEX,
            productOrOptionData = ProductOrOptionData(
                existingProduct = product,
                token = product.token,
                customLeadTimeRange = customLeadTimeRange,
                existingCustomLeadTimeRange = existingCustomLeadTimeRange,
            ),
            rowGroupHasErrors = false,
        )
        val changedRows = writer.write(
            product = product,
            parseResult = ProductOrOptionDataParser.ParseResult(
                product = product,
                inventoryMapping = mapOf(),
                prepacks = listOf(),
                productOptionMapping = mapOf(SINGLE_ROW_OPTION_KEY to ROW_INDEX),
                prepackMapping = mapOf(),
                reducedTaxRate = null,
                productAttributesModified = false,
                warnings = listOf(),
                customLeadTimeRange = customLeadTimeRange,
                existingCustomLeadTimeRange = existingCustomLeadTimeRange,
            ),
            productOrOptionDataRows = listOf(row),
            importLogger = importLogger,
        )
        return row to changedRows
    }

    private fun takeLeadTimeRequests(): List<FakeProductLeadTimeUpdater.LeadTimeUpdate> {
        return productLeadTimeUpdater.takeUpdates()
    }
}
