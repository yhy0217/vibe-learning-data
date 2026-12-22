package com.faire.catalogs.bulk_products

import com.faire.catalogs.bulk_products.ProductColumnIdentifier.MINIMUM_ORDER_QUANTITY
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_NAME
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.SELLING_METHOD
import com.faire.catalogs.bulk_products.service.EntityLevelBulkProductImportRunLogGrouper
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.BulkProductImportIssue
import com.faire.proto.data.BulkProductImportIssue.Code.CELL_TOO_LONG
import com.faire.proto.data.BulkProductImportIssue.Code.GROUP_REQUIRED_MISSING
import com.faire.proto.data.BulkProductImportRunLog
import com.faire.proto.data.BulkProductImportRunLog.EntityAction.ENTITY_CREATED
import com.faire.proto.data.BulkProductImportRunLog.EntityAction.ENTITY_CREATED_DRAFT
import com.faire.proto.data.BulkProductImportRunLog.EntityAction.ENTITY_UNCHANGED
import com.faire.proto.data.BulkProductImportRunLog.ImportStatus.ERROR_INVALID_ROW
import com.faire.proto.data.BulkProductImportRunLog.ImportStatus.ROW_SUCCESS
import com.faire.proto.data.BulkProductImportRunLog.ImportStatus.ROW_WARNING
import com.faire.proto.data.EntityLevelBulkProductImportRunLog
import com.faire.proto.data.GroupedBulkProductImportRunLog
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val CELL_ERROR_MESSAGE = "'Random' is not a valid numeric value"
private const val CASE_QUANTITY_COLUMN = "case_quantity"
private const val MINIMUM_ORDER_COLUMN = "minimum_order_quantity"
private const val WARNING_MESSAGE = "Inventory will be updated"
private const val DRAFT_MESSAGE = "Saved as Draft: add an image to publish"
private const val GROUPED_PRODUCT_NAME = "Cool Blanket"
private const val GROUPED_PRODUCT_TOKEN = "p_phmm6ws5rz"
private const val OTHER_PRODUCT_NAME = "Warm Blanket"
private const val NAME_TOO_LONG_MESSAGE = "Value for Product Name exceeds max length of 60"
private const val MISSING_SELLING_METHOD_MESSAGE = "Required fields are missing: Selling Method"
private const val MISSING_MINIMUM_ORDER_MESSAGE = "Required fields are missing: Minimum Order Quantity"
private const val JOINED_MISSING_FIELDS_MESSAGE =
    "Required fields are missing: Selling Method, Minimum Order Quantity"

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class EntityLevelBulkProductImportRunLogGrouperTest {

    @Test
    fun `empty grouped logs for empty logs`() {
        val entityLogs = listOf<EntityLevelBulkProductImportRunLog>()

        val fakeIterator = sequenceOf(entityLogs).iterator()
        val groupedLogs = EntityLevelBulkProductImportRunLogGrouper.getGroupedBulkProductImportRunLogs(fakeIterator)

        assertThat(groupedLogs).isEmpty()
    }

    @Test
    fun `created products and products with errors are in separate groups`() {
        val entityLogs = listOf(
            EntityLevelBulkProductImportRunLog(
                rowNumber = 4,
                productName = "Cool Blanket",
                productToken = "p_phmm6ws5rz",
                status = ROW_SUCCESS,
                action = ENTITY_CREATED_DRAFT,
                statusMessage = null,
                englishStatusMessage = null,
            ),
            EntityLevelBulkProductImportRunLog(
                rowNumber = 5,
                productName = "Cool Blanket",
                productToken = "p_phmm6ws5rz",
                status = ROW_SUCCESS,
                action = ENTITY_CREATED_DRAFT,
                statusMessage = null,
                englishStatusMessage = null,
            ),
            EntityLevelBulkProductImportRunLog(
                rowNumber = 6,
                productName = "Nice Blanket",
                status = ERROR_INVALID_ROW,
                statusMessage = "Value for Product Name exceeds max length of 60",
                englishStatusMessage = "Value for Product Name exceeds max length of 60",
            ),
            EntityLevelBulkProductImportRunLog(
                rowNumber = 7,
                productName = "Nice Blanket",
                status = ERROR_INVALID_ROW,
                statusMessage = "Value for Product Name exceeds max length of 60",
                englishStatusMessage = "Value for Product Name exceeds max length of 60",
            ),
        )

        val fakeIterator = sequenceOf(entityLogs).iterator()
        val groupedLogs = EntityLevelBulkProductImportRunLogGrouper.getGroupedBulkProductImportRunLogs(fakeIterator)

        assertThat(groupedLogs)
            .containsExactly(
                GroupedBulkProductImportRunLog(
                    rowNumberStart = 4,
                    rowNumberEnd = 5,
                    productToken = "p_phmm6ws5rz",
                    productName = "Cool Blanket",
                    status = ROW_SUCCESS,
                    action = ENTITY_CREATED_DRAFT,
                ),
                GroupedBulkProductImportRunLog(
                    rowNumberStart = 6,
                    rowNumberEnd = 7,
                    productName = "Nice Blanket",
                    productToken = "",
                    status = ERROR_INVALID_ROW,
                    statusMessage = "Value for Product Name exceeds max length of 60",
                    englishStatusMessage = "Value for Product Name exceeds max length of 60",
                ),
            )
    }

    @Test
    fun `grouped success logs keep live catalog lifecycle`() {
        val entityLogs = listOf(
            EntityLevelBulkProductImportRunLog(
                rowNumber = 4,
                productName = GROUPED_PRODUCT_NAME,
                productToken = GROUPED_PRODUCT_TOKEN,
                status = ROW_SUCCESS,
                action = ENTITY_CREATED_DRAFT,
                productLifecycleState = PUBLISHED,
            ),
            EntityLevelBulkProductImportRunLog(
                rowNumber = 5,
                productName = GROUPED_PRODUCT_NAME,
                productToken = GROUPED_PRODUCT_TOKEN,
                status = ROW_SUCCESS,
                action = ENTITY_CREATED_DRAFT,
                productLifecycleState = PUBLISHED,
            ),
        )

        val groupedLogs = EntityLevelBulkProductImportRunLogGrouper.getGroupedBulkProductImportRunLogs(
            sequenceOf(entityLogs).iterator(),
        )

        assertThat(groupedLogs).containsExactly(
            GroupedBulkProductImportRunLog(
                rowNumberStart = 4,
                rowNumberEnd = 5,
                productToken = GROUPED_PRODUCT_TOKEN,
                productName = GROUPED_PRODUCT_NAME,
                status = ROW_SUCCESS,
                action = ENTITY_CREATED_DRAFT,
                productLifecycleState = PUBLISHED,
            ),
        )
    }

    @Test
    fun `created products with different names are in separate groups`() {
        val entityLogs = listOf(
            EntityLevelBulkProductImportRunLog(
                rowNumber = 4,
                productName = "Cool Blanket",
                productToken = "p_phmm6ws5rz",
                status = ROW_SUCCESS,
                action = ENTITY_CREATED_DRAFT,
                statusMessage = null,
                englishStatusMessage = null,
            ),
            EntityLevelBulkProductImportRunLog(
                rowNumber = 5,
                productName = "Cool Blanket",
                productToken = "p_phmm6ws5rz",
                status = ROW_SUCCESS,
                action = ENTITY_CREATED_DRAFT,
                statusMessage = null,
                englishStatusMessage = null,
            ),
            EntityLevelBulkProductImportRunLog(
                rowNumber = 6,
                productName = "Pumpkin Cape",
                productToken = "p_tzkazhvksp",
                status = ROW_SUCCESS,
                action = ENTITY_CREATED,
                statusMessage = null,
                englishStatusMessage = null,
            ),
            EntityLevelBulkProductImportRunLog(
                rowNumber = 7,
                productName = "Spooky Blanket",
                productToken = "p_8muwthca3q",
                status = ROW_SUCCESS,
                action = ENTITY_CREATED_DRAFT,
                statusMessage = null,
                englishStatusMessage = null,
            ),
        )

        val fakeIterator = sequenceOf(entityLogs).iterator()
        val groupedLogs = EntityLevelBulkProductImportRunLogGrouper.getGroupedBulkProductImportRunLogs(fakeIterator)

        assertThat(groupedLogs)
            .containsExactly(
                GroupedBulkProductImportRunLog(
                    rowNumberStart = 4,
                    rowNumberEnd = 5,
                    productToken = "p_phmm6ws5rz",
                    productName = "Cool Blanket",
                    status = ROW_SUCCESS,
                    action = ENTITY_CREATED_DRAFT,
                ),
                GroupedBulkProductImportRunLog(
                    rowNumberStart = 6,
                    rowNumberEnd = 6,
                    productToken = "p_tzkazhvksp",
                    productName = "Pumpkin Cape",
                    status = ROW_SUCCESS,
                    action = ENTITY_CREATED,
                ),
                GroupedBulkProductImportRunLog(
                    rowNumberStart = 7,
                    rowNumberEnd = 7,
                    productToken = "p_8muwthca3q",
                    productName = "Spooky Blanket",
                    status = ROW_SUCCESS,
                    action = ENTITY_CREATED_DRAFT,
                ),
            )
    }

    @Test
    fun `products with different errors are in separate groups`() {
        val entityLogs = listOf(
            EntityLevelBulkProductImportRunLog(
                rowNumber = 4,
                status = ERROR_INVALID_ROW,
                statusMessage = "Value for Product Name exceeds max length of 60",
                englishStatusMessage = "Value for Product Name exceeds max length of 60",
            ),
            EntityLevelBulkProductImportRunLog(
                rowNumber = 5,
                status = ERROR_INVALID_ROW,
                statusMessage = "Value for Product Name exceeds max length of 60",
                englishStatusMessage = "Value for Product Name exceeds max length of 60",
            ),
            EntityLevelBulkProductImportRunLog(
                rowNumber = 6,
                productName = "Nice Blanket",
                status = ERROR_INVALID_ROW,
                statusMessage = "'Random' is not a valid numeric value for Minimum Order Quantity",
                englishStatusMessage = "'Random' is not a valid numeric value for Minimum Order Quantity",
            ),
        )

        val fakeIterator = sequenceOf(entityLogs).iterator()
        val groupedLogs = EntityLevelBulkProductImportRunLogGrouper.getGroupedBulkProductImportRunLogs(fakeIterator)

        assertThat(groupedLogs)
            .containsExactly(
                GroupedBulkProductImportRunLog(
                    rowNumberStart = 4,
                    rowNumberEnd = 5,
                    productName = "",
                    productToken = "",
                    status = ERROR_INVALID_ROW,
                    statusMessage = "Value for Product Name exceeds max length of 60",
                    englishStatusMessage = "Value for Product Name exceeds max length of 60",
                ),
                GroupedBulkProductImportRunLog(
                    rowNumberStart = 6,
                    rowNumberEnd = 6,
                    productName = "Nice Blanket",
                    productToken = "",
                    status = ERROR_INVALID_ROW,
                    statusMessage = "'Random' is not a valid numeric value for Minimum Order Quantity",
                    englishStatusMessage = "'Random' is not a valid numeric value for Minimum Order Quantity",
                ),
            )
    }

    @Test
    fun `products with the same error and different names are in same group when the row numbers are contiguous`() {
        val entityLogs = listOf(
            EntityLevelBulkProductImportRunLog(
                rowNumber = 4,
                productName = "Nice Blanket",
                status = ERROR_INVALID_ROW,
                statusMessage = "Value for Product Name exceeds max length of 60",
                englishStatusMessage = "Value for Product Name exceeds max length of 60",
            ),
            EntityLevelBulkProductImportRunLog(
                rowNumber = 5,
                productName = "Cool Blanket",
                status = ERROR_INVALID_ROW,
                statusMessage = "Required fields are missing: Product Type",
                englishStatusMessage = "Required fields are missing: Product Type",
            ),
            EntityLevelBulkProductImportRunLog(
                rowNumber = 6,
                productName = "Cooler Blanket",
                status = ERROR_INVALID_ROW,
                statusMessage = "Value for Product Name exceeds max length of 60",
                englishStatusMessage = "Value for Product Name exceeds max length of 60",
            ),
            EntityLevelBulkProductImportRunLog(
                rowNumber = 7,
                productName = "Warm Blanket",
                status = ERROR_INVALID_ROW,
                statusMessage = "Value for Product Name exceeds max length of 60",
                englishStatusMessage = "Value for Product Name exceeds max length of 60",
            ),
        )

        val fakeIterator = sequenceOf(entityLogs).iterator()
        val groupedLogs = EntityLevelBulkProductImportRunLogGrouper.getGroupedBulkProductImportRunLogs(fakeIterator)

        assertThat(groupedLogs)
            .containsExactly(
                GroupedBulkProductImportRunLog(
                    rowNumberStart = 4,
                    rowNumberEnd = 4,
                    productName = "Nice Blanket",
                    productToken = "",
                    status = ERROR_INVALID_ROW,
                    statusMessage = "Value for Product Name exceeds max length of 60",
                    englishStatusMessage = "Value for Product Name exceeds max length of 60",
                ),
                GroupedBulkProductImportRunLog(
                    rowNumberStart = 5,
                    rowNumberEnd = 5,
                    productName = "Cool Blanket",
                    productToken = "",
                    status = ERROR_INVALID_ROW,
                    statusMessage = "Required fields are missing: Product Type",
                    englishStatusMessage = "Required fields are missing: Product Type",
                ),
                GroupedBulkProductImportRunLog(
                    rowNumberStart = 6,
                    rowNumberEnd = 7,
                    productName = "",
                    productToken = "",
                    status = ERROR_INVALID_ROW,
                    statusMessage = "Value for Product Name exceeds max length of 60",
                    englishStatusMessage = "Value for Product Name exceeds max length of 60",
                ),
            )
    }

    @Test
    fun `errors of different products with the same message keep one entry per product when kept per product`() {
        val nameTooLongIssue = issue(NAME_TOO_LONG_MESSAGE, CELL_TOO_LONG, PRODUCT_NAME.name)
        val entityLogs = listOf(
            groupedProductErrorLog(rowNumber = 4, issue = nameTooLongIssue),
            groupedProductErrorLog(rowNumber = 5, issue = nameTooLongIssue),
            otherProductErrorLog(rowNumber = 6, issue = nameTooLongIssue),
        )

        val groupedLogs = EntityLevelBulkProductImportRunLogGrouper.getGroupedBulkProductImportRunLogs(
            sequenceOf(entityLogs).iterator(),
            keepErrorsPerProduct = true,
        )

        assertThat(groupedLogs).containsExactly(
            groupedProductErrorEntry(rowNumberStart = 4, rowNumberEnd = 5, issue = nameTooLongIssue),
            otherProductErrorEntry(rowNumber = 6, issue = nameTooLongIssue),
        )
    }

    @Test
    fun `errors of different products with the same message merge without a product when not kept per product`() {
        val nameTooLongIssue = issue(NAME_TOO_LONG_MESSAGE, CELL_TOO_LONG, PRODUCT_NAME.name)
        val entityLogs = listOf(
            groupedProductErrorLog(rowNumber = 4, issue = nameTooLongIssue),
            groupedProductErrorLog(rowNumber = 5, issue = nameTooLongIssue),
            otherProductErrorLog(rowNumber = 6, issue = nameTooLongIssue),
        )

        val groupedLogs = EntityLevelBulkProductImportRunLogGrouper.getGroupedBulkProductImportRunLogs(
            sequenceOf(entityLogs).iterator(),
            keepErrorsPerProduct = false,
        )

        assertThat(groupedLogs).containsExactly(
            GroupedBulkProductImportRunLog(
                rowNumberStart = 4,
                rowNumberEnd = 6,
                productName = "",
                productToken = "",
                status = ERROR_INVALID_ROW,
                statusMessage = NAME_TOO_LONG_MESSAGE,
                englishStatusMessage = NAME_TOO_LONG_MESSAGE,
                issues = listOf(nameTooLongIssue),
            ),
        )
    }

    @Test
    fun `missing field lines give one entry per product and field when kept per product`() {
        val missingSellingMethod = issue(MISSING_SELLING_METHOD_MESSAGE, GROUP_REQUIRED_MISSING, SELLING_METHOD.name)
        val missingMinimumOrder = issue(
            MISSING_MINIMUM_ORDER_MESSAGE,
            GROUP_REQUIRED_MISSING,
            MINIMUM_ORDER_QUANTITY.name,
        )
        val entityLogs = listOf(
            groupedProductErrorLog(rowNumber = 4, issue = missingSellingMethod),
            groupedProductErrorLog(rowNumber = 4, issue = missingMinimumOrder),
            otherProductErrorLog(rowNumber = 5, issue = missingSellingMethod),
        )

        val groupedLogs = EntityLevelBulkProductImportRunLogGrouper.getGroupedBulkProductImportRunLogs(
            sequenceOf(entityLogs).iterator(),
            keepErrorsPerProduct = true,
        )

        assertThat(groupedLogs).containsExactly(
            groupedProductErrorEntry(rowNumberStart = 4, rowNumberEnd = 4, issue = missingSellingMethod),
            groupedProductErrorEntry(rowNumberStart = 4, rowNumberEnd = 4, issue = missingMinimumOrder),
            otherProductErrorEntry(rowNumber = 5, issue = missingSellingMethod),
        )
    }

    @Test
    fun `missing field lines of different products merge without a product when not kept per product`() {
        val missingSellingMethod = issue(MISSING_SELLING_METHOD_MESSAGE, GROUP_REQUIRED_MISSING, SELLING_METHOD.name)
        val missingMinimumOrder = issue(
            MISSING_MINIMUM_ORDER_MESSAGE,
            GROUP_REQUIRED_MISSING,
            MINIMUM_ORDER_QUANTITY.name,
        )
        val entityLogs = listOf(
            groupedProductErrorLog(rowNumber = 4, issue = missingSellingMethod),
            groupedProductErrorLog(rowNumber = 4, issue = missingMinimumOrder),
            otherProductErrorLog(rowNumber = 5, issue = missingSellingMethod),
        )

        val groupedLogs = EntityLevelBulkProductImportRunLogGrouper.getGroupedBulkProductImportRunLogs(
            sequenceOf(entityLogs).iterator(),
            keepErrorsPerProduct = false,
        )

        assertThat(groupedLogs).containsExactly(
            GroupedBulkProductImportRunLog(
                rowNumberStart = 4,
                rowNumberEnd = 5,
                productName = "",
                productToken = "",
                status = ERROR_INVALID_ROW,
                statusMessage = MISSING_SELLING_METHOD_MESSAGE,
                englishStatusMessage = MISSING_SELLING_METHOD_MESSAGE,
                issues = listOf(missingSellingMethod),
            ),
            groupedProductErrorEntry(rowNumberStart = 4, rowNumberEnd = 4, issue = missingMinimumOrder),
        )
    }

    @Test
    fun `historical joined missing fields lines without a code or column keep one entry per product`() {
        val joinedMissingFields = issue(JOINED_MISSING_FIELDS_MESSAGE, code = null, columnIdentifier = null)
        val entityLogs = listOf(
            groupedProductErrorLog(rowNumber = 4, issue = joinedMissingFields),
            otherProductErrorLog(rowNumber = 5, issue = joinedMissingFields),
        )

        val groupedLogs = EntityLevelBulkProductImportRunLogGrouper.getGroupedBulkProductImportRunLogs(
            sequenceOf(entityLogs).iterator(),
            keepErrorsPerProduct = true,
        )

        assertThat(groupedLogs).containsExactly(
            groupedProductErrorEntry(rowNumberStart = 4, rowNumberEnd = 4, issue = joinedMissingFields),
            otherProductErrorEntry(rowNumber = 5, issue = joinedMissingFields),
        )
    }

    @Test
    fun `success and warning entries are the same whether or not errors are kept per product`() {
        val warningIssue = BulkProductImportIssue(message = WARNING_MESSAGE)
        val entityLogs = listOf(
            EntityLevelBulkProductImportRunLog(
                rowNumber = 4,
                productName = GROUPED_PRODUCT_NAME,
                productToken = GROUPED_PRODUCT_TOKEN,
                status = ROW_WARNING,
                statusMessage = WARNING_MESSAGE,
                issues = listOf(warningIssue),
            ),
            EntityLevelBulkProductImportRunLog(
                rowNumber = 4,
                productName = GROUPED_PRODUCT_NAME,
                productToken = GROUPED_PRODUCT_TOKEN,
                status = ROW_SUCCESS,
                action = ENTITY_CREATED,
            ),
            EntityLevelBulkProductImportRunLog(
                rowNumber = 5,
                productName = OTHER_PRODUCT_NAME,
                status = ROW_WARNING,
                statusMessage = WARNING_MESSAGE,
                issues = listOf(warningIssue),
            ),
            EntityLevelBulkProductImportRunLog(
                rowNumber = 5,
                productName = OTHER_PRODUCT_NAME,
                status = ROW_SUCCESS,
                action = ENTITY_CREATED,
            ),
        )

        val keptPerProduct = EntityLevelBulkProductImportRunLogGrouper.getGroupedBulkProductImportRunLogs(
            sequenceOf(entityLogs).iterator(),
            keepErrorsPerProduct = true,
        )
        val notKeptPerProduct = EntityLevelBulkProductImportRunLogGrouper.getGroupedBulkProductImportRunLogs(
            sequenceOf(entityLogs).iterator(),
            keepErrorsPerProduct = false,
        )

        assertThat(keptPerProduct).hasSize(4).isEqualTo(notKeptPerProduct)
    }

    @Test
    fun `products with multiple errors for a row are grouped correctly`() {
        val entityLogs = listOf(
            EntityLevelBulkProductImportRunLog(
                rowNumber = 4,
                productName = "Random Product",
                status = ERROR_INVALID_ROW,
                statusMessage = "'Random' is not a valid numeric value for Case Quantity",
                englishStatusMessage = "'Random' is not a valid numeric value for Case Quantity",
            ),
            EntityLevelBulkProductImportRunLog(
                rowNumber = 4,
                productName = "Random Product",
                status = ERROR_INVALID_ROW,
                statusMessage = "'Random' is not a valid numeric value for Minimum Order Quantity",
                englishStatusMessage = "'Random' is not a valid numeric value for Minimum Order Quantity",
            ),
            EntityLevelBulkProductImportRunLog(
                rowNumber = 5,
                status = ERROR_INVALID_ROW,
                statusMessage = "One hundred is not a valid wholesale price",
                englishStatusMessage = "One hundred is not a valid wholesale price",
            ),
            EntityLevelBulkProductImportRunLog(
                rowNumber = 5,
                status = ERROR_INVALID_ROW,
                statusMessage = "'Random' is not a valid numeric value for Minimum Order Quantity",
                englishStatusMessage = "'Random' is not a valid numeric value for Minimum Order Quantity",
            ),
        )

        val fakeIterator = sequenceOf(entityLogs).iterator()
        val groupedLogs = EntityLevelBulkProductImportRunLogGrouper.getGroupedBulkProductImportRunLogs(fakeIterator)

        assertThat(groupedLogs)
            .containsExactly(
                GroupedBulkProductImportRunLog(
                    rowNumberStart = 4,
                    rowNumberEnd = 4,
                    productName = "Random Product",
                    productToken = "",
                    status = ERROR_INVALID_ROW,
                    statusMessage = "'Random' is not a valid numeric value for Case Quantity",
                    englishStatusMessage = "'Random' is not a valid numeric value for Case Quantity",
                ),
                GroupedBulkProductImportRunLog(
                    rowNumberStart = 4,
                    rowNumberEnd = 5,
                    productToken = "",
                    productName = "",
                    status = ERROR_INVALID_ROW,
                    statusMessage = "'Random' is not a valid numeric value for Minimum Order Quantity",
                    englishStatusMessage = "'Random' is not a valid numeric value for Minimum Order Quantity",
                ),
                GroupedBulkProductImportRunLog(
                    rowNumberStart = 5,
                    rowNumberEnd = 5,
                    productToken = "",
                    productName = "",
                    status = ERROR_INVALID_ROW,
                    statusMessage = "One hundred is not a valid wholesale price",
                    englishStatusMessage = "One hundred is not a valid wholesale price",
                ),
            )
    }

    @Test
    fun `warning logs are grouped correctly`() {
        val entityLogs = listOf(
            EntityLevelBulkProductImportRunLog(
                rowNumber = 4,
                productName = "Neat Blanket",
                productToken = "p_phmm6ws5rz",
                status = ROW_SUCCESS,
                action = ENTITY_CREATED_DRAFT,
                statusMessage = null,
                englishStatusMessage = null,
            ),
            EntityLevelBulkProductImportRunLog(
                rowNumber = 5,
                productName = "Cool Blanket",
                productToken = "p_tzkazhvksp",
                status = ROW_WARNING,
                statusMessage = "Inventory might have changed since the sheet was downloaded.",
                englishStatusMessage = "Inventory might have changed since the sheet was downloaded.",
            ),
            EntityLevelBulkProductImportRunLog(
                rowNumber = 6,
                productName = "Cool Blanket",
                productToken = "p_tzkazhvksp",
                status = ROW_WARNING,
                statusMessage = "Inventory might have changed since the sheet was downloaded.",
                englishStatusMessage = "Inventory might have changed since the sheet was downloaded.",
            ),
            EntityLevelBulkProductImportRunLog(
                rowNumber = 5,
                productName = "Cool Blanket",
                productToken = "p_tzkazhvksp",
                status = ROW_SUCCESS,
                action = ENTITY_UNCHANGED,
            ),
            EntityLevelBulkProductImportRunLog(
                rowNumber = 6,
                productName = "Cool Blanket",
                productToken = "p_tzkazhvksp",
                status = ROW_SUCCESS,
                action = ENTITY_UNCHANGED,
            ),
            EntityLevelBulkProductImportRunLog(
                rowNumber = 7,
                status = ERROR_INVALID_ROW,
                statusMessage = "Value for Product Name exceeds max length of 60",
                englishStatusMessage = "Value for Product Name exceeds max length of 60",
            ),
        )

        val fakeIterator = sequenceOf(entityLogs).iterator()
        val groupedLogs = EntityLevelBulkProductImportRunLogGrouper.getGroupedBulkProductImportRunLogs(fakeIterator)

        assertThat(groupedLogs)
            .containsExactly(
                GroupedBulkProductImportRunLog(
                    rowNumberStart = 4,
                    rowNumberEnd = 4,
                    productToken = "p_phmm6ws5rz",
                    productName = "Neat Blanket",
                    status = ROW_SUCCESS,
                    action = ENTITY_CREATED_DRAFT,
                ),
                GroupedBulkProductImportRunLog(
                    rowNumberStart = 5,
                    rowNumberEnd = 6,
                    productToken = "p_tzkazhvksp",
                    productName = "Cool Blanket",
                    status = ROW_WARNING,
                    statusMessage = "Inventory might have changed since the sheet was downloaded.",
                    englishStatusMessage = "Inventory might have changed since the sheet was downloaded.",
                ),
                GroupedBulkProductImportRunLog(
                    rowNumberStart = 5,
                    rowNumberEnd = 6,
                    productToken = "p_tzkazhvksp",
                    productName = "Cool Blanket",
                    status = ROW_SUCCESS,
                    action = ENTITY_UNCHANGED,
                ),
                GroupedBulkProductImportRunLog(
                    rowNumberStart = 7,
                    rowNumberEnd = 7,
                    productToken = "",
                    productName = "",
                    status = ERROR_INVALID_ROW,
                    statusMessage = "Value for Product Name exceeds max length of 60",
                    englishStatusMessage = "Value for Product Name exceeds max length of 60",
                ),
            )
    }

    @Test
    fun `different consecutive products with warning logs are not grouped`() {
        val entityLogs = listOf(
            EntityLevelBulkProductImportRunLog(
                rowNumber = 4,
                productName = "Cool Blanket",
                productToken = "p_tzkazhvksp",
                status = ROW_WARNING,
                statusMessage = "Inventory might have changed since the sheet was downloaded.",
                englishStatusMessage = "Inventory might have changed since the sheet was downloaded.",
            ),
            EntityLevelBulkProductImportRunLog(
                rowNumber = 5,
                productName = "New Blanket",
                productToken = "p_8muwthca3q",
                status = ROW_WARNING,
                statusMessage = "Inventory might have changed since the sheet was downloaded.",
                englishStatusMessage = "Inventory might have changed since the sheet was downloaded.",
            ),
            EntityLevelBulkProductImportRunLog(
                rowNumber = 4,
                productName = "Cool Blanket",
                productToken = "p_tzkazhvksp",
                status = ROW_SUCCESS,
                action = ENTITY_UNCHANGED,
            ),
            EntityLevelBulkProductImportRunLog(
                rowNumber = 5,
                productName = "New Blanket",
                productToken = "p_8muwthca3q",
                status = ROW_SUCCESS,
                action = ENTITY_UNCHANGED,
            ),
        )

        val fakeIterator = sequenceOf(entityLogs).iterator()
        val groupedLogs = EntityLevelBulkProductImportRunLogGrouper.getGroupedBulkProductImportRunLogs(fakeIterator)

        assertThat(groupedLogs)
            .containsExactly(
                GroupedBulkProductImportRunLog(
                    rowNumberStart = 4,
                    rowNumberEnd = 4,
                    productToken = "p_tzkazhvksp",
                    productName = "Cool Blanket",
                    status = ROW_WARNING,
                    statusMessage = "Inventory might have changed since the sheet was downloaded.",
                    englishStatusMessage = "Inventory might have changed since the sheet was downloaded.",
                ),
                GroupedBulkProductImportRunLog(
                    rowNumberStart = 5,
                    rowNumberEnd = 5,
                    productToken = "p_8muwthca3q",
                    productName = "New Blanket",
                    status = ROW_WARNING,
                    statusMessage = "Inventory might have changed since the sheet was downloaded.",
                    englishStatusMessage = "Inventory might have changed since the sheet was downloaded.",
                ),
                GroupedBulkProductImportRunLog(
                    rowNumberStart = 4,
                    rowNumberEnd = 4,
                    productToken = "p_tzkazhvksp",
                    productName = "Cool Blanket",
                    status = ROW_SUCCESS,
                    action = ENTITY_UNCHANGED,
                ),
                GroupedBulkProductImportRunLog(
                    rowNumberStart = 5,
                    rowNumberEnd = 5,
                    productToken = "p_8muwthca3q",
                    productName = "New Blanket",
                    status = ROW_SUCCESS,
                    action = ENTITY_UNCHANGED,
                ),
            )
    }

    @Test
    fun `error logs with a success in the middle are not are merged`() {
        val entityLogs = listOf(
            EntityLevelBulkProductImportRunLog(
                rowNumber = 4,
                productName = "Random Product",
                status = ERROR_INVALID_ROW,
                statusMessage = "'Random' is not a valid numeric value for Case Quantity",
                englishStatusMessage = "'Random' is not a valid numeric value for Case Quantity",
            ),
            EntityLevelBulkProductImportRunLog(
                rowNumber = 5,
                productName = "Cool Blanket",
                productToken = "p_phmm6ws5rz",
                status = ROW_SUCCESS,
                action = ENTITY_CREATED_DRAFT,
                statusMessage = null,
                englishStatusMessage = null,
            ),
            EntityLevelBulkProductImportRunLog(
                rowNumber = 6,
                productName = "Random Product",
                status = ERROR_INVALID_ROW,
                statusMessage = "'Random' is not a valid numeric value for Case Quantity",
                englishStatusMessage = "'Random' is not a valid numeric value for Case Quantity",
            ),
        )

        val fakeIterator = sequenceOf(entityLogs).iterator()
        val groupedLogs = EntityLevelBulkProductImportRunLogGrouper.getGroupedBulkProductImportRunLogs(fakeIterator)

        assertThat(groupedLogs)
            .containsExactly(
                GroupedBulkProductImportRunLog(
                    rowNumberStart = 4,
                    rowNumberEnd = 4,
                    productName = "Random Product",
                    productToken = "",
                    status = ERROR_INVALID_ROW,
                    statusMessage = "'Random' is not a valid numeric value for Case Quantity",
                    englishStatusMessage = "'Random' is not a valid numeric value for Case Quantity",
                ),
                GroupedBulkProductImportRunLog(
                    rowNumberStart = 5,
                    rowNumberEnd = 5,
                    productToken = "p_phmm6ws5rz",
                    productName = "Cool Blanket",
                    status = ROW_SUCCESS,
                    action = ENTITY_CREATED_DRAFT,
                ),
                GroupedBulkProductImportRunLog(
                    rowNumberStart = 6,
                    rowNumberEnd = 6,
                    productName = "Random Product",
                    productToken = "",
                    status = ERROR_INVALID_ROW,
                    statusMessage = "'Random' is not a valid numeric value for Case Quantity",
                    englishStatusMessage = "'Random' is not a valid numeric value for Case Quantity",
                ),
            )
    }

    @Test
    fun `grouped error entry carries the distinct issues of its grouped lines in row order`() {
        val caseQuantityIssue = cellErrorIssue(CASE_QUANTITY_COLUMN)
        val minimumOrderIssue = cellErrorIssue(MINIMUM_ORDER_COLUMN)
        val entityLogs = listOf(
            cellErrorLog(rowNumber = 4, issue = caseQuantityIssue),
            cellErrorLog(rowNumber = 5, issue = minimumOrderIssue),
            cellErrorLog(rowNumber = 6, issue = caseQuantityIssue),
        )

        val groupedLogs = EntityLevelBulkProductImportRunLogGrouper.getGroupedBulkProductImportRunLogs(
            sequenceOf(entityLogs).iterator(),
        )

        assertThat(groupedLogs).containsExactly(
            GroupedBulkProductImportRunLog(
                rowNumberStart = 4,
                rowNumberEnd = 6,
                productName = GROUPED_PRODUCT_NAME,
                productToken = GROUPED_PRODUCT_TOKEN,
                status = ERROR_INVALID_ROW,
                statusMessage = CELL_ERROR_MESSAGE,
                englishStatusMessage = CELL_ERROR_MESSAGE,
                issues = listOf(caseQuantityIssue, minimumOrderIssue),
            ),
        )
    }

    @Test
    fun `warning entry keeps its own issues and the success entry of the same row also carries the note`() {
        val warningIssue = BulkProductImportIssue(message = WARNING_MESSAGE)
        val entityLogs = listOf(
            EntityLevelBulkProductImportRunLog(
                rowNumber = 4,
                productName = GROUPED_PRODUCT_NAME,
                productToken = GROUPED_PRODUCT_TOKEN,
                status = ROW_WARNING,
                statusMessage = WARNING_MESSAGE,
                issues = listOf(warningIssue),
            ),
            EntityLevelBulkProductImportRunLog(
                rowNumber = 4,
                productName = GROUPED_PRODUCT_NAME,
                productToken = GROUPED_PRODUCT_TOKEN,
                status = ROW_SUCCESS,
                action = ENTITY_CREATED,
            ),
            EntityLevelBulkProductImportRunLog(
                rowNumber = 5,
                productName = GROUPED_PRODUCT_NAME,
                productToken = GROUPED_PRODUCT_TOKEN,
                status = ROW_SUCCESS,
                action = ENTITY_CREATED,
            ),
        )

        val groupedLogs = EntityLevelBulkProductImportRunLogGrouper.getGroupedBulkProductImportRunLogs(
            sequenceOf(entityLogs).iterator(),
        )

        assertThat(groupedLogs).containsExactly(
            GroupedBulkProductImportRunLog(
                rowNumberStart = 4,
                rowNumberEnd = 4,
                productName = GROUPED_PRODUCT_NAME,
                productToken = GROUPED_PRODUCT_TOKEN,
                status = ROW_WARNING,
                statusMessage = WARNING_MESSAGE,
                issues = listOf(warningIssue),
            ),
            GroupedBulkProductImportRunLog(
                rowNumberStart = 4,
                rowNumberEnd = 5,
                productName = GROUPED_PRODUCT_NAME,
                productToken = GROUPED_PRODUCT_TOKEN,
                status = ROW_SUCCESS,
                action = ENTITY_CREATED,
                issues = listOf(warningIssue),
            ),
        )
    }

    @Test
    fun `saved product with notes on two rows carries each distinct note once in row order`() {
        val draftIssue = BulkProductImportIssue(message = DRAFT_MESSAGE)
        val warningIssue = BulkProductImportIssue(message = WARNING_MESSAGE)
        val entityLogs = listOf(
            groupedProductLog(rowNumber = 4, status = ROW_WARNING, message = DRAFT_MESSAGE, issue = draftIssue),
            groupedProductLog(rowNumber = 4, status = ROW_WARNING, message = WARNING_MESSAGE, issue = warningIssue),
            groupedProductLog(rowNumber = 4, status = ROW_SUCCESS),
            groupedProductLog(rowNumber = 5, status = ROW_WARNING, message = WARNING_MESSAGE, issue = warningIssue),
            groupedProductLog(rowNumber = 5, status = ROW_SUCCESS),
            groupedProductLog(rowNumber = 6, status = ROW_SUCCESS),
        )

        val groupedLogs = EntityLevelBulkProductImportRunLogGrouper.getGroupedBulkProductImportRunLogs(
            sequenceOf(entityLogs).iterator(),
        )

        assertThat(groupedLogs).containsExactly(
            GroupedBulkProductImportRunLog(
                rowNumberStart = 4,
                rowNumberEnd = 4,
                productName = GROUPED_PRODUCT_NAME,
                productToken = GROUPED_PRODUCT_TOKEN,
                status = ROW_WARNING,
                statusMessage = DRAFT_MESSAGE,
                issues = listOf(draftIssue),
            ),
            GroupedBulkProductImportRunLog(
                rowNumberStart = 4,
                rowNumberEnd = 5,
                productName = GROUPED_PRODUCT_NAME,
                productToken = GROUPED_PRODUCT_TOKEN,
                status = ROW_WARNING,
                statusMessage = WARNING_MESSAGE,
                issues = listOf(warningIssue),
            ),
            GroupedBulkProductImportRunLog(
                rowNumberStart = 4,
                rowNumberEnd = 6,
                productName = GROUPED_PRODUCT_NAME,
                productToken = GROUPED_PRODUCT_TOKEN,
                status = ROW_SUCCESS,
                action = ENTITY_CREATED,
                issues = listOf(draftIssue, warningIssue),
            ),
        )
    }

    private fun groupedProductLog(
        rowNumber: Int,
        status: BulkProductImportRunLog.ImportStatus,
        message: String? = null,
        issue: BulkProductImportIssue? = null,
    ): EntityLevelBulkProductImportRunLog {
        return EntityLevelBulkProductImportRunLog(
            rowNumber = rowNumber,
            productName = GROUPED_PRODUCT_NAME,
            productToken = GROUPED_PRODUCT_TOKEN,
            status = status,
            action = ENTITY_CREATED.takeIf { status == ROW_SUCCESS },
            statusMessage = message,
            issues = listOfNotNull(issue),
        )
    }

    private fun cellErrorIssue(columnIdentifier: String): BulkProductImportIssue {
        return BulkProductImportIssue(
            message = CELL_ERROR_MESSAGE,
            englishMessage = CELL_ERROR_MESSAGE,
            columnIdentifier = columnIdentifier,
        )
    }

    private fun cellErrorLog(rowNumber: Int, issue: BulkProductImportIssue): EntityLevelBulkProductImportRunLog {
        return EntityLevelBulkProductImportRunLog(
            rowNumber = rowNumber,
            productName = GROUPED_PRODUCT_NAME,
            productToken = GROUPED_PRODUCT_TOKEN,
            status = ERROR_INVALID_ROW,
            statusMessage = CELL_ERROR_MESSAGE,
            englishStatusMessage = CELL_ERROR_MESSAGE,
            issues = listOf(issue),
        )
    }

    private fun issue(
        message: String,
        code: BulkProductImportIssue.Code?,
        columnIdentifier: String?,
    ): BulkProductImportIssue {
        return BulkProductImportIssue(
            code = code,
            message = message,
            englishMessage = message,
            columnIdentifier = columnIdentifier,
        )
    }

    private fun groupedProductErrorLog(
        rowNumber: Int,
        issue: BulkProductImportIssue,
    ): EntityLevelBulkProductImportRunLog {
        return errorLog(
            rowNumber = rowNumber,
            productName = GROUPED_PRODUCT_NAME,
            productToken = GROUPED_PRODUCT_TOKEN,
            issue = issue,
        )
    }

    private fun otherProductErrorLog(
        rowNumber: Int,
        issue: BulkProductImportIssue,
    ): EntityLevelBulkProductImportRunLog {
        return errorLog(rowNumber = rowNumber, productName = OTHER_PRODUCT_NAME, productToken = null, issue = issue)
    }

    private fun errorLog(
        rowNumber: Int,
        productName: String,
        productToken: String?,
        issue: BulkProductImportIssue,
    ): EntityLevelBulkProductImportRunLog {
        return EntityLevelBulkProductImportRunLog(
            rowNumber = rowNumber,
            productName = productName,
            productToken = productToken,
            status = ERROR_INVALID_ROW,
            statusMessage = issue.message,
            englishStatusMessage = issue.englishMessage,
            issues = listOf(issue),
        )
    }

    private fun groupedProductErrorEntry(
        rowNumberStart: Int,
        rowNumberEnd: Int,
        issue: BulkProductImportIssue,
    ): GroupedBulkProductImportRunLog {
        return errorEntry(
            rowNumberStart = rowNumberStart,
            rowNumberEnd = rowNumberEnd,
            productName = GROUPED_PRODUCT_NAME,
            productToken = GROUPED_PRODUCT_TOKEN,
            issue = issue,
        )
    }

    private fun otherProductErrorEntry(rowNumber: Int, issue: BulkProductImportIssue): GroupedBulkProductImportRunLog {
        return errorEntry(
            rowNumberStart = rowNumber,
            rowNumberEnd = rowNumber,
            productName = OTHER_PRODUCT_NAME,
            productToken = "",
            issue = issue,
        )
    }

    private fun errorEntry(
        rowNumberStart: Int,
        rowNumberEnd: Int,
        productName: String,
        productToken: String,
        issue: BulkProductImportIssue,
    ): GroupedBulkProductImportRunLog {
        return GroupedBulkProductImportRunLog(
            rowNumberStart = rowNumberStart,
            rowNumberEnd = rowNumberEnd,
            productName = productName,
            productToken = productToken,
            status = ERROR_INVALID_ROW,
            statusMessage = issue.message,
            englishStatusMessage = issue.englishMessage,
            issues = listOf(issue),
        )
    }
}
