package com.faire.catalogs.bulk_products

import com.faire.catalogs.bulk_products.mapper.service.toLinesheetConfigType
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.BulkProductImportRun.LinesheetConfigType.ETSY_LINESHEET
import com.faire.proto.data.BulkProductImportRun.LinesheetConfigType.FAIRE_LEGACY_MULTI_IMAGE_COLUMN_LINESHEET
import com.faire.proto.data.BulkProductImportRun.LinesheetConfigType.FAIRE_LINESHEET
import com.faire.proto.data.BulkProductImportRun.LinesheetConfigType.LINESHEET_CONFIG_TYPE_UNKNOWN
import com.faire.proto.data.BulkProductImportRun.LinesheetConfigType.SHOPIFY_LINESHEET
import com.faire.proto.data.BulkProductImportRun.LinesheetConfigType.WOO_COMMERCE_LINESHEET
import com.faire.proto.data.BulkUploadDocumentClassification.BULK_UPLOAD_DOCUMENT_CLASSIFICATION_UNKNOWN
import com.faire.proto.data.BulkUploadDocumentClassification.ERROR
import com.faire.proto.data.BulkUploadDocumentClassification.ETSY_TEMPLATE
import com.faire.proto.data.BulkUploadDocumentClassification.FAIRE_LEGACY_MULTI_IMAGE_COLUMN_TEMPLATE
import com.faire.proto.data.BulkUploadDocumentClassification.FAIRE_TEMPLATE
import com.faire.proto.data.BulkUploadDocumentClassification.SHOPIFY_TEMPLATE
import com.faire.proto.data.BulkUploadDocumentClassification.USER_TEMPLATE
import com.faire.proto.data.BulkUploadDocumentClassification.WOO_COMMERCE_TEMPLATE
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class BulkUploadDocumentClassificationToLinesheetConfigTypeTest {
    @Test
    fun `maps ETSY_TEMPLATE to ETSY_LINESHEET`() {
        assertThat(ETSY_TEMPLATE.toLinesheetConfigType()).isEqualTo(ETSY_LINESHEET)
    }

    @Test
    fun `maps FAIRE_LEGACY_MULTI_IMAGE_COLUMN_TEMPLATE to FAIRE_LEGACY_MULTI_IMAGE_COLUMN_LINESHEET`() {
        assertThat(FAIRE_LEGACY_MULTI_IMAGE_COLUMN_TEMPLATE.toLinesheetConfigType())
            .isEqualTo(FAIRE_LEGACY_MULTI_IMAGE_COLUMN_LINESHEET)
    }

    @Test
    fun `maps FAIRE_TEMPLATE to FAIRE_LINESHEET`() {
        assertThat(FAIRE_TEMPLATE.toLinesheetConfigType()).isEqualTo(FAIRE_LINESHEET)
    }

    @Test
    fun `maps WOO_COMMERCE_TEMPLATE to WOO_COMMERCE_LINESHEET`() {
        assertThat(WOO_COMMERCE_TEMPLATE.toLinesheetConfigType()).isEqualTo(WOO_COMMERCE_LINESHEET)
    }

    @Test
    fun `maps SHOPIFY_TEMPLATE to SHOPIFY_LINESHEET`() {
        assertThat(SHOPIFY_TEMPLATE.toLinesheetConfigType()).isEqualTo(SHOPIFY_LINESHEET)
    }

    @Test
    fun `maps unclassified templates to LINESHEET_CONFIG_TYPE_UNKNOWN`() {
        assertThat(BULK_UPLOAD_DOCUMENT_CLASSIFICATION_UNKNOWN.toLinesheetConfigType())
            .isEqualTo(LINESHEET_CONFIG_TYPE_UNKNOWN)
        assertThat(USER_TEMPLATE.toLinesheetConfigType()).isEqualTo(LINESHEET_CONFIG_TYPE_UNKNOWN)
        assertThat(ERROR.toLinesheetConfigType()).isEqualTo(LINESHEET_CONFIG_TYPE_UNKNOWN)
    }
}
