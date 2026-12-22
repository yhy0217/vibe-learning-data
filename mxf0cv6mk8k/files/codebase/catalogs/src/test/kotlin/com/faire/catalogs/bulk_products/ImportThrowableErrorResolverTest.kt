package com.faire.catalogs.bulk_products

import com.faire.api.ApiException.Companion.badRequest
import com.faire.api.ApiException.Companion.internalServiceException
import com.faire.api.InternalServiceException
import com.faire.catalogs.bulk_products.errors.service.SharedErrorKeyOverride.SheetArg
import com.faire.catalogs.bulk_products.errors.service.SheetArgValues
import com.faire.catalogs.bulk_products.service.BulkImportError
import com.faire.catalogs.bulk_products.service.ImportException
import com.faire.catalogs.bulk_products.service.ImportThrowableErrorResolver
import com.faire.catalogs.bulk_products.service.key
import com.faire.core.localization.FakeEnglishStringTranslator
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey
import com.faire.localization.StringTranslator
import com.faire.product.exceptions.ProductValidationException
import com.faire.product.exceptions.ProductValidationException.Type.COUNTERFEIT_PRODUCT
import com.faire.product.exceptions.ProductValidationException.Type.CUSTOMIZATION_TOO_MANY_ACTIVE_FIELDS
import com.faire.product.exceptions.ProductValidationException.Type.EXPECTED_ENDING_SHIP_DATE_TOO_FAR_INTO_THE_FUTURE
import com.faire.product.exceptions.ProductValidationException.Type.MIN_ORDER_QTY_CANNOT_BE_NEGATIVE
import com.faire.product.exceptions.ProductValidationException.Type.MIN_ORDER_QTY_MUST_BE_MULTIPLE_OF_UNIT_MULTIPLIER
import com.faire.product.exceptions.ProductValidationException.Type.NAME_CONTAINS_HTML
import com.faire.product.exceptions.ProductValidationException.Type.NAME_IS_MISSING
import com.faire.product.exceptions.ProductValidationException.Type.NAME_TOO_LONG
import com.faire.product.exceptions.ProductValidationException.Type.NO_OPTION_PRICING_IN_CURRENCY_OR_USD
import com.faire.product.exceptions.ProductValidationException.Type.OPTION_TARIFF_CODE_INVALID
import com.faire.product.exceptions.ProductValidationException.Type.OPTION_TARIFF_CODE_TOO_LONG
import com.faire.product.exceptions.ProductValidationException.Type.PRE_ORDERABLE_CANNOT_BE_BACKORDERED
import com.faire.product.exceptions.ProductValidationException.Type.PROHIBITED_PRODUCT
import com.faire.product.exceptions.ProductValidationException.Type.RETAIL_PRICE_EXCEEDS_MAXIMUM_ALLOWED
import com.faire.product.exceptions.ProductValidationException.Type.RETAIL_PRICE_NEEDS_TO_BE_IN_BETWEEN_MULTIPLE_OF_WHOLESALE
import com.faire.product.exceptions.ProductValidationException.Type.WHOLESALE_PRICE_IS_NON_POSITIVE
import com.faire.proto.data.ApiError
import com.faire.proto.data.BulkProductImportIssue.Code.CATALOGS_UNMAPPED
import com.faire.proto.data.BulkProductImportIssue.Code.CATALOGS_VALIDATION
import com.faire.proto.data.BulkProductImportIssue.Code.CELL_CODE_INVALID
import com.faire.proto.data.BulkProductImportIssue.Code.CELL_INVALID_VALUE
import com.faire.proto.data.BulkProductImportIssue.Code.CELL_TOO_LONG
import com.faire.proto.data.BulkProductImportIssue.Code.CUSTOMIZATION_TOO_MANY_FIELDS
import com.faire.proto.data.BulkProductImportIssue.Code.ID_DELETE_CONFLICT
import com.faire.proto.data.BulkProductImportIssue.Code.ID_NAME_MISSING
import com.faire.proto.data.BulkProductImportIssue.Code.IMAGE_REQUIRED
import com.faire.proto.data.BulkProductImportIssue.Code.PRICE_MISSING
import com.faire.proto.data.BulkProductImportIssue.Code.PRICE_RATIO_INVALID
import com.faire.proto.data.BulkProductImportIssue.Code.SELLING_CASE_MOQ_INVALID
import com.faire.proto.data.BulkProductImportIssue.Code.SYS_UNEXPECTED
import com.faire.service.LocalizedMessage
import com.faire.service.ServiceException
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.util.Properties

private const val CATALOGS_MESSAGE = "Catalogs validation failed"
private const val CATALOGS_SERVICE_STRINGS = "catalogs/strings_en.properties"
private const val UNEXPECTED_CATALOGS_ERROR_KEY = "xlsx_bulk_uploader.error.unexpected_catalogs_error"
private const val UNEXPECTED_CATALOGS_ERROR = "We couldn’t save this product because of an unexpected problem."
private const val NAME_MISSING_MESSAGE = "This product needs a name. Add one in the Product Name column."
private const val CANNOT_DELETE_IN_ACTIVE_INVOICES = "ProductDeletionException.CANNOT_DELETE_PRODUCT_IN_ACTIVE_INVOICES"
private const val OPEN_INVOICE_NUMBERS = "#ABC123, #DEF456"
private const val DELETE_BLOCKED_BY_OPEN_INVOICE_MESSAGE =
    "This product can’t be deleted while it’s on an open invoice (#ABC123, #DEF456). Try again once the invoice " +
        "is closed. To hide it from retailers now, set Product Status to “Unpublished”."
private const val MOQ_NOT_MULTIPLE_OF_CASE_SIZE_MESSAGE =
    "Minimum Order Quantity has to be a multiple of Case Size. Change one of the two values."
private const val LONG_TARIFF_CODE = "12345678901"
private const val TARIFF_CODE_MAX_LENGTH = 10
private const val TARIFF_CODE_TOO_LONG_MESSAGE =
    "Tariff code 12345678901 is too long. Shorten it in HS6 Tariff Code to 10 characters or fewer."
private const val INVALID_HS6_TARIFF_CODE_KEY =
    "ProductTariffInformationUpdaterServiceException.INVALID_HS6_TARIFF_CODE"
private const val RETAIL_PRICE_EXCEEDS_MAXIMUM_KEY = "product.validation.retail_price_exceeds_maximum_price"
private const val SHIP_DATE_TOO_FAR_KEY = "product.validation.expected_ship_date_end_too_far_into_the_future"
private const val MAX_RETAIL_PRICE = "$10,000"
private const val TARIFF_CODE_UPDATE_SERVICE_ERROR_CODE =
    "ProductTariffInformationUpdaterServiceException.HS6_TARIFF_CODE_UPDATE_EXCEPTION"
private const val PROHIBITED_PRODUCT_MESSAGE =
    "This product cannot be published because it does not meet Faire's product guidelines"

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class ImportThrowableErrorResolverTest {
    private val stringTranslator = mockk<StringTranslator>(relaxed = true)
    private val englishStringTranslator = FakeEnglishStringTranslator()
    private val catalogsServiceCopy = loadCatalogsServiceCopy()

    @Test
    fun `import exception returns its bulk import error`() {
        val error = BulkImportError(englishMessage = "english", localizedMessage = "localized")

        assertThat(ImportThrowableErrorResolver.resolve(ImportException(error), stringTranslator)).isEqualTo(error)
    }

    @Test
    fun `api exception without a mapped service error code shows the unexpected catalogs error instead of its message`() {
        every {
            stringTranslator.get(any<LocaleKey>(), UNEXPECTED_CATALOGS_ERROR_KEY, *anyVararg())
        } returns UNEXPECTED_CATALOGS_ERROR
        every { stringTranslator.get(UNEXPECTED_CATALOGS_ERROR_KEY, *anyVararg()) } returns UNEXPECTED_CATALOGS_ERROR

        val resolved = ImportThrowableErrorResolver.resolve(badRequest("Cannot delete product"), stringTranslator)

        assertThat(resolved).isEqualTo(
            BulkImportError(
                englishMessage = UNEXPECTED_CATALOGS_ERROR,
                localizedMessage = UNEXPECTED_CATALOGS_ERROR,
                key = UNEXPECTED_CATALOGS_ERROR_KEY,
                code = CATALOGS_UNMAPPED,
            ),
        )
    }

    @Test
    fun `api exception with a catalogs service error code uses its specific code`() {
        val exception = ProductValidationException(type = MIN_ORDER_QTY_CANNOT_BE_NEGATIVE)

        val resolved = ImportThrowableErrorResolver.resolve(catalogsApiException(exception.errorCode), stringTranslator)

        assertThat(resolved).isEqualTo(
            BulkImportError(
                englishMessage = CATALOGS_MESSAGE,
                localizedMessage = CATALOGS_MESSAGE,
                code = SELLING_CASE_MOQ_INVALID,
            ),
        )
    }

    @Test
    fun `api exception for a catalogs error without arguments uses the bulk upload key and copy`() {
        val exception = ProductValidationException(type = NAME_IS_MISSING)

        val resolved = ImportThrowableErrorResolver.resolve(catalogsApiException(exception.errorCode), englishStringTranslator)

        assertThat(resolved).isEqualTo(
            BulkImportError(
                englishMessage = NAME_MISSING_MESSAGE,
                localizedMessage = NAME_MISSING_MESSAGE,
                key = "xlsx_bulk_uploader.error.name_missing",
                code = ID_NAME_MISSING,
            ),
        )
    }

    @Test
    fun `api exception for a catalogs error that needs arguments keeps the catalogs message`() {
        val exception = ProductValidationException(type = CUSTOMIZATION_TOO_MANY_ACTIVE_FIELDS)

        val resolved = ImportThrowableErrorResolver.resolve(catalogsApiException(exception.errorCode), englishStringTranslator)

        assertThat(resolved).isEqualTo(
            BulkImportError(
                englishMessage = CATALOGS_MESSAGE,
                localizedMessage = CATALOGS_MESSAGE,
                code = CUSTOMIZATION_TOO_MANY_FIELDS,
            ),
        )
    }

    @Test
    fun `product validation exception uses the bulk upload key with its arguments`() {
        val exception = ProductValidationException(
            type = OPTION_TARIFF_CODE_TOO_LONG,
            localizedMessage = LocalizedMessage(
                OPTION_TARIFF_CODE_TOO_LONG.localizationKey,
                LONG_TARIFF_CODE,
                TARIFF_CODE_MAX_LENGTH,
            ),
        )

        val resolved = ImportThrowableErrorResolver.resolve(exception, englishStringTranslator)

        assertThat(resolved).isEqualTo(
            BulkImportError(
                englishMessage = TARIFF_CODE_TOO_LONG_MESSAGE,
                localizedMessage = TARIFF_CODE_TOO_LONG_MESSAGE,
                key = "xlsx_bulk_uploader.error.tariff_code_too_long",
                code = CELL_CODE_INVALID,
            ),
        )
    }

    @Test
    fun `api exception with an unknown service error code is catalogs unmapped`() {
        val resolved = ImportThrowableErrorResolver.resolve(catalogsApiException("SomeOtherException.SOME_TYPE"), stringTranslator)

        assertThat(resolved?.code).isEqualTo(CATALOGS_UNMAPPED)
    }

    @Test
    fun `catalogs validation error resolves to the same code over rpc and in process`() {
        val exception = ProductValidationException(
            type = RETAIL_PRICE_NEEDS_TO_BE_IN_BETWEEN_MULTIPLE_OF_WHOLESALE,
            localizedMessage = LocalizedMessage("product.validation.retail_price_needs_to_be_between_wholesale_multiple"),
        )

        assertThat(ImportThrowableErrorResolver.resolve(exception, stringTranslator)?.code).isEqualTo(PRICE_RATIO_INVALID)
        assertThat(ImportThrowableErrorResolver.resolve(catalogsApiException(exception.errorCode), stringTranslator)?.code)
            .isEqualTo(PRICE_RATIO_INVALID)
    }

    @Test
    fun `product validation exception is localized as a service exception with its key and catalogs code`() {
        every {
            stringTranslator.get(any<LocaleKey>(), any<String>(), *anyVararg())
        } returns PROHIBITED_PRODUCT_MESSAGE
        every {
            stringTranslator.get(any<String>(), *anyVararg())
        } returns PROHIBITED_PRODUCT_MESSAGE

        val exception = ProductValidationException(type = PROHIBITED_PRODUCT, debugMessage = PROHIBITED_PRODUCT_MESSAGE)

        val resolved = ImportThrowableErrorResolver.resolve(exception, stringTranslator)

        assertThat(resolved).isEqualTo(
            BulkImportError(
                englishMessage = PROHIBITED_PRODUCT_MESSAGE,
                localizedMessage = PROHIBITED_PRODUCT_MESSAGE,
                key = exception.localizedMessage!!.localizationKey,
                code = CATALOGS_VALIDATION,
            ),
        )
    }

    @Test
    fun `api exception for html in a product name uses the bulk upload copy`() {
        val resolved = ImportThrowableErrorResolver.resolve(
            catalogsApiException(ProductValidationException(NAME_CONTAINS_HTML).errorCode),
            englishStringTranslator,
        )

        assertThat(resolved).isEqualTo(
            catalogsValidationError(
                key = "xlsx_bulk_uploader.error.name_contains_html",
                message = "Product names can’t include HTML tags or code. Remove them from Product Name.",
            ),
        )
        assertThat(englishStringTranslator.get(NAME_CONTAINS_HTML.localizationKey))
            .isEqualTo("Product name cannot contain HTML or markup")
    }

    @Test
    fun `api exception for a counterfeit product uses the bulk upload copy`() {
        val resolved = ImportThrowableErrorResolver.resolve(
            catalogsApiException(ProductValidationException(COUNTERFEIT_PRODUCT).errorCode),
            englishStringTranslator,
        )

        assertThat(resolved).isEqualTo(
            catalogsValidationError(
                key = "xlsx_bulk_uploader.error.counterfeit_product",
                message = "This product can’t be published because it was flagged as counterfeit. " +
                    "Contact Faire support if you think this is a mistake.",
            ),
        )
        assertThat(englishStringTranslator.get(COUNTERFEIT_PRODUCT.localizationKey))
            .isEqualTo("Product has been marked as counterfeit and cannot be published")
    }

    @Test
    fun `preorder that sells when out of stock uses the bulk upload copy`() {
        val resolved = ImportThrowableErrorResolver.resolve(ProductValidationException(PRE_ORDERABLE_CANNOT_BE_BACKORDERED), englishStringTranslator)

        assertThat(resolved).isEqualTo(
            catalogsValidationError(
                key = "xlsx_bulk_uploader.error.preorder_cannot_be_backordered",
                message = "Preorder products can’t also sell when out of stock. " +
                    "Set Preorder or Continue selling when out of stock to “No”.",
            ),
        )
        assertThat(englishStringTranslator.get(PRE_ORDERABLE_CANNOT_BE_BACKORDERED.localizationKey))
            .isEqualTo("Product that is preorderable cannot be backordered")
    }

    @Test
    fun `api exception for a ship date too far out fills in the preorder year limit`() {
        val exception = ProductValidationException(EXPECTED_ENDING_SHIP_DATE_TOO_FAR_INTO_THE_FUTURE)

        val resolved = ImportThrowableErrorResolver.resolve(catalogsApiException(exception.errorCode), englishStringTranslator)

        assertThat(resolved).isEqualTo(
            catalogsValidationError(
                key = "xlsx_bulk_uploader.error.ship_date_too_far_in_future",
                message = "The ship date is more than 2 years away. Choose a date within 2 years in Ship By End Date.",
            ),
        )
        assertThat(catalogsServiceCopy.getProperty(SHIP_DATE_TOO_FAR_KEY))
            .isEqualTo("Cannot set an expected ship date more than {0} years in the future")
    }

    @Test
    fun `api exception for a min order quantity that is not a multiple of case size uses the bulk upload copy`() {
        val exception = ProductValidationException(MIN_ORDER_QTY_MUST_BE_MULTIPLE_OF_UNIT_MULTIPLIER)

        val resolved = ImportThrowableErrorResolver.resolve(catalogsApiException(exception.errorCode), englishStringTranslator)

        assertThat(resolved).isEqualTo(
            BulkImportError(
                englishMessage = MOQ_NOT_MULTIPLE_OF_CASE_SIZE_MESSAGE,
                localizedMessage = MOQ_NOT_MULTIPLE_OF_CASE_SIZE_MESSAGE,
                key = "xlsx_bulk_uploader.error.moq_not_multiple_of_case_size",
                code = SELLING_CASE_MOQ_INVALID,
            ),
        )
        assertThat(englishStringTranslator.get(MIN_ORDER_QTY_MUST_BE_MULTIPLE_OF_UNIT_MULTIPLIER.localizationKey))
            .isEqualTo("Product minimum order quantity must be a multiple of case size")
    }

    @Test
    fun `api exception for an option missing a brand currency or usd price is a missing price`() {
        val exception = ProductValidationException(NO_OPTION_PRICING_IN_CURRENCY_OR_USD)

        val resolved = ImportThrowableErrorResolver.resolve(catalogsApiException(exception.errorCode), englishStringTranslator)

        assertThat(resolved).isEqualTo(
            BulkImportError(englishMessage = CATALOGS_MESSAGE, localizedMessage = CATALOGS_MESSAGE, code = PRICE_MISSING),
        )
    }

    @Test
    fun `catalogs rejection of a delete on an open invoice uses the bulk upload copy with the invoice numbers`() {
        val exception = object : ServiceException() {
            override val localizedMessage = LocalizedMessage(CANNOT_DELETE_IN_ACTIVE_INVOICES, OPEN_INVOICE_NUMBERS)
        }

        val resolved = ImportThrowableErrorResolver.resolve(exception, englishStringTranslator)

        assertThat(resolved).isEqualTo(
            BulkImportError(
                englishMessage = DELETE_BLOCKED_BY_OPEN_INVOICE_MESSAGE,
                localizedMessage = DELETE_BLOCKED_BY_OPEN_INVOICE_MESSAGE,
                key = "xlsx_bulk_uploader.error.delete_blocked_by_open_invoice",
                code = ID_DELETE_CONFLICT,
            ),
        )
    }

    @Test
    fun `api exception for a delete on an open invoice keeps the catalogs message as a delete conflict`() {
        val resolved = ImportThrowableErrorResolver.resolve(
            catalogsApiException(CANNOT_DELETE_IN_ACTIVE_INVOICES),
            englishStringTranslator,
        )

        assertThat(resolved).isEqualTo(
            BulkImportError(englishMessage = CATALOGS_MESSAGE, localizedMessage = CATALOGS_MESSAGE, code = ID_DELETE_CONFLICT),
        )
    }

    @Test
    fun `api exception for a non positive wholesale price names the price column from the sheet`() {
        val resolved = ImportThrowableErrorResolver.resolve(
            catalogsApiException(ProductValidationException(WHOLESALE_PRICE_IS_NON_POSITIVE).errorCode),
            englishStringTranslator,
        ) { sheetArg ->
            listOf("CAD Unit Wholesale Price").takeIf { sheetArg == SheetArg.NON_POSITIVE_WHOLESALE_PRICE_COLUMN }
        }

        assertThat(resolved).isEqualTo(
            catalogsValidationError(
                key = "xlsx_bulk_uploader.error.price_not_positive",
                message = "CAD Unit Wholesale Price must be more than 0. Enter a price above 0 for a single unit.",
            ),
        )
        assertThat(catalogsServiceCopy.getProperty("product.validation.wholesale_price_is_non_positive"))
            .isEqualTo("{0} wholesale price must be greater than zero.")
    }

    @Test
    fun `retail price over the maximum names the price column and limit from the sheet`() {
        val exception = ProductValidationException(
            type = RETAIL_PRICE_EXCEEDS_MAXIMUM_ALLOWED,
            localizedMessage = LocalizedMessage(RETAIL_PRICE_EXCEEDS_MAXIMUM_KEY, MAX_RETAIL_PRICE),
        )

        val resolved = ImportThrowableErrorResolver.resolve(exception, englishStringTranslator) { sheetArg ->
            listOf("USD Unit Retail Price", MAX_RETAIL_PRICE).takeIf { sheetArg == SheetArg.RETAIL_PRICE_OVER_MAX }
        }

        assertThat(resolved).isEqualTo(
            catalogsValidationError(
                key = "xlsx_bulk_uploader.error.retail_price_over_max",
                message = "USD Unit Retail Price must be less than $MAX_RETAIL_PRICE. " +
                    "Check the price for a typo, like an extra zero.",
            ),
        )
        assertThat(catalogsServiceCopy.getProperty(RETAIL_PRICE_EXCEEDS_MAXIMUM_KEY))
            .isEqualTo("Please add a retail price less than {0}.")
    }

    @Test
    fun `api exception for an invalid tariff code uses the tariff code from the sheet`() {
        val exception = catalogsApiException(TARIFF_CODE_UPDATE_SERVICE_ERROR_CODE)

        val resolved = ImportThrowableErrorResolver.resolve(exception, englishStringTranslator) {
            listOf("999999", 1)
        }

        assertThat(resolved).isEqualTo(
            catalogsValidationError(
                key = "xlsx_bulk_uploader.error.invalid_hs6_tariff_code",
                message = "Tariff code 999999 isn’t a valid HS6 code. " +
                    "Check it and fix it in HS6 Tariff Code, or leave the cell blank.",
            ),
        )
        assertThat(catalogsServiceCopy.getProperty(INVALID_HS6_TARIFF_CODE_KEY))
            .isEqualTo("Please enter a valid HS6 Tariff Code.")
    }

    @Test
    fun `api exception for an invalid tariff code keeps the catalogs message without a code from the sheet`() {
        val exception = catalogsApiException(TARIFF_CODE_UPDATE_SERVICE_ERROR_CODE)

        val resolved = ImportThrowableErrorResolver.resolve(exception, englishStringTranslator)

        assertThat(resolved).isEqualTo(
            BulkImportError(
                englishMessage = CATALOGS_MESSAGE,
                localizedMessage = CATALOGS_MESSAGE,
                code = CATALOGS_VALIDATION,
            ),
        )
    }

    @Test
    fun `product option with an invalid tariff code uses the tariff code from the sheet over rpc and in process`() {
        val exception = ProductValidationException(
            type = OPTION_TARIFF_CODE_INVALID,
            localizedMessage = LocalizedMessage("product_option.validation.tariff_code_invalid"),
        )
        val tariffCodeFromSheet = SheetArgValues { listOf("999999", 1) }

        val resolved = listOf(catalogsApiException(exception.errorCode), exception)
            .map { ImportThrowableErrorResolver.resolve(it, englishStringTranslator, tariffCodeFromSheet) }

        val expected = catalogsValidationError(
            key = "xlsx_bulk_uploader.error.invalid_hs6_tariff_code",
            message = "Tariff code 999999 isn’t a valid HS6 code. " +
                "Check it and fix it in HS6 Tariff Code, or leave the cell blank.",
        )
        assertThat(resolved).containsExactly(expected, expected)
    }

    @Test
    fun `product option with several invalid tariff codes lists them all`() {
        val exception = ProductValidationException(
            type = OPTION_TARIFF_CODE_INVALID,
            localizedMessage = LocalizedMessage("product_option.validation.tariff_code_invalid"),
        )

        val resolved = ImportThrowableErrorResolver.resolve(exception, englishStringTranslator) { listOf("711720, 711721", 2) }

        assertThat(resolved).isEqualTo(
            catalogsValidationError(
                key = "xlsx_bulk_uploader.error.invalid_hs6_tariff_code",
                message = "2 tariff codes aren’t valid HS6 codes. " +
                    "Check them and fix them in HS6 Tariff Code, or leave the cells blank: 711720, 711721",
            ),
        )
    }

    @Test
    fun `mapped product validation exception uses the code of its family`() {
        val resolved = ImportThrowableErrorResolver.resolve(ProductValidationException(type = NAME_TOO_LONG), stringTranslator)

        assertThat(resolved?.code).isEqualTo(CELL_TOO_LONG)
    }

    @Test
    fun `service exception with an unknown key is catalogs unmapped`() {
        val exception = object : ServiceException() {
            override val localizedMessage = LocalizedMessage("catalogs.some_unmapped_error")
        }

        val resolved = ImportThrowableErrorResolver.resolve(exception, stringTranslator)

        assertThat(resolved?.key).isEqualTo("catalogs.some_unmapped_error")
        assertThat(resolved?.code).isEqualTo(CATALOGS_UNMAPPED)
    }

    @Test
    fun `catalogs rejection with a known raw message uses its bulk upload key and code`() {
        val resolved = listOf(
            "Failed to createImages",
            "Failed to updateImages",
            "Cannot create a product with more than one customization",
            "Cannot update a product with more than one customization",
            "Cannot activate a product without images",
            "Overrides cannot be deleted for something doesn't exist",
        ).map { message ->
            ImportThrowableErrorResolver.resolve(catalogsRejection(message), stringTranslator)?.let { it.key to it.code }
        }

        assertThat(resolved).containsExactly(
            "xlsx_bulk_uploader.error.image_save_failed" to SYS_UNEXPECTED,
            "xlsx_bulk_uploader.error.image_save_failed" to SYS_UNEXPECTED,
            "xlsx_bulk_uploader.error.single_customization_only" to CUSTOMIZATION_TOO_MANY_FIELDS,
            "xlsx_bulk_uploader.error.single_customization_only" to CUSTOMIZATION_TOO_MANY_FIELDS,
            "xlsx_bulk_uploader.error.image_required_for_active_products" to IMAGE_REQUIRED,
            "xlsx_bulk_uploader.error.translation_not_found" to CELL_INVALID_VALUE,
        )
    }

    @Test
    fun `fulfillment barcode in use rejection names the barcode`() {
        val rejection = catalogsRejection(
            "Fulfillment barcode 4820148900118 is already used—every option must have a unique barcode.",
        )

        val resolved = ImportThrowableErrorResolver.resolve(rejection, englishStringTranslator)

        assertThat(resolved?.englishMessage).isEqualTo(
            "Fulfillment barcode 4820148900118 is already used by another option. " +
                "Give each option its own fulfillment barcode.",
        )
        assertThat(resolved?.code).isEqualTo(CELL_INVALID_VALUE)
    }

    @Test
    fun `fulfillment barcodes in use rejection names every barcode with plural copy`() {
        val rejection = catalogsRejection(
            "Fulfillment barcodes 4820148900118, 4820148900119 are already used—" +
                "every option must have a unique barcode.",
        )

        val resolved = ImportThrowableErrorResolver.resolve(rejection, englishStringTranslator)

        assertThat(resolved?.englishMessage).isEqualTo(
            "Fulfillment barcodes 4820148900118, 4820148900119 are already used by other options. " +
                "Give each option its own fulfillment barcode.",
        )
        assertThat(resolved?.code).isEqualTo(CELL_INVALID_VALUE)
    }

    @Test
    fun `fulfillment barcodes in use many rejection names the first barcodes`() {
        val rejection = catalogsRejection(
            "Fulfillment barcodes 4820148900118, 4820148900119, 4820148900120 and more are already used—" +
                "every option must have a unique barcode.",
        )

        val resolved = ImportThrowableErrorResolver.resolve(rejection, englishStringTranslator)

        assertThat(resolved?.englishMessage).isEqualTo(
            "Fulfillment barcodes 4820148900118, 4820148900119, 4820148900120 and more are already used by " +
                "other options. Give each option its own fulfillment barcode.",
        )
        assertThat(resolved?.code).isEqualTo(CELL_INVALID_VALUE)
    }

    @Test
    fun `too many fulfillment barcodes rejection names the limit`() {
        val rejection = catalogsRejection("Each option can have up to 20 fulfillment barcodes.")

        val resolved = ImportThrowableErrorResolver.resolve(rejection, englishStringTranslator)

        assertThat(resolved?.englishMessage).isEqualTo(
            "Each option can have up to 20 fulfillment barcodes.",
        )
        assertThat(resolved?.code).isEqualTo(CELL_INVALID_VALUE)
    }

    @Test
    fun `fulfillment barcode invalid characters rejection uses the bulk upload copy`() {
        val rejection = catalogsRejection(
            "Fulfillment barcode must contain only letters, numbers, dashes, underscores, or parentheses—" +
                "no spaces or other special characters.",
        )

        val resolved = ImportThrowableErrorResolver.resolve(rejection, englishStringTranslator)

        assertThat(resolved?.englishMessage).isEqualTo(
            "Fulfillment barcode can only contain letters, numbers, dashes, underscores, or parentheses. " +
                "Remove any spaces or other special characters.",
        )
        assertThat(resolved?.code).isEqualTo(CELL_INVALID_VALUE)
    }

    @Test
    fun `unknown throwable resolves to null`() {
        assertThat(ImportThrowableErrorResolver.resolve(IllegalStateException("boom"), stringTranslator)).isNull()
    }

    private fun catalogsRejection(message: String): InternalServiceException =
        internalServiceException(ApiError(statusCode = 400, message = message))

    private fun loadCatalogsServiceCopy(): Properties {
        val properties = Properties()
        checkNotNull(javaClass.classLoader.getResourceAsStream(CATALOGS_SERVICE_STRINGS)).use(properties::load)
        return properties
    }

    private fun catalogsValidationError(key: String, message: String): BulkImportError = BulkImportError(
        englishMessage = message,
        localizedMessage = message,
        key = key,
        code = CATALOGS_VALIDATION,
    )

    private fun catalogsApiException(serviceErrorCode: String): InternalServiceException = internalServiceException(
        ApiError(statusCode = 400, message = CATALOGS_MESSAGE, serviceErrorCode = serviceErrorCode),
    )
}
