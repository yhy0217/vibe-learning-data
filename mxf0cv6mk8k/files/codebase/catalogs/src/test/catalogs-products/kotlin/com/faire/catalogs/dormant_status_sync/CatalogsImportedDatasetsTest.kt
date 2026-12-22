package com.faire.catalogs.dormant_status_sync

import com.faire.core.dataimport.ImportedDatasetConventionCheck.assertConventions
import com.faire.core.dataimport.ImportedDatasetSchemaParityCheck.assertSchemaParity
import com.faire.core.dataimport.ImportedQueueParityCheck.assertMatchesManifest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.junit.jupiter.api.Test

private const val MANIFEST_RESOURCE = "/imported-datasets.json"

@TagProductArea(ProductArea.PRODUCT_PURCHASABILITY)
internal class CatalogsImportedDatasetsTest {
    @Test
    fun `every registered dataset follows the naming conventions for its queue, job class and table`() {
        for (dataset in ProductDormantStatusDatasets.ALL) {
            assertConventions(dataset)
        }
    }

    @Test
    fun `every registered dataset declares exactly the fields its entity maps`() {
        for (dataset in ProductDormantStatusDatasets.ALL) {
            assertSchemaParity(dataset)
        }
    }

    @Test
    fun `the registered datasets match what the warehouse publishes`() {
        val manifest = checkNotNull(javaClass.getResource(MANIFEST_RESOURCE)).readText()

        assertMatchesManifest(ProductDormantStatusDatasets.ALL, manifest)
    }
}
