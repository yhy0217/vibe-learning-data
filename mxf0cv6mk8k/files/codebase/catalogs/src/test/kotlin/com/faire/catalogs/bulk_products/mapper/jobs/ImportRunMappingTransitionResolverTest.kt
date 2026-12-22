package com.faire.catalogs.bulk_products.mapper.jobs

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.BulkProductImportRun.ImportStatus
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class ImportRunMappingTransitionResolverTest {
    @Test
    fun `resolve returns RETRY_MAPPING when the run is already mapping`() {
        assertThat(ImportRunMappingTransitionResolver.resolve(ImportStatus.MAPPING))
            .isEqualTo(ImportRunMappingTransition.RETRY_MAPPING)
    }

    @Test
    fun `resolve returns START_MAPPING when the run is pending`() {
        assertThat(ImportRunMappingTransitionResolver.resolve(ImportStatus.PENDING))
            .isEqualTo(ImportRunMappingTransition.START_MAPPING)
    }

    @Test
    fun `resolve returns REJECT when the run has already been submitted`() {
        assertThat(ImportRunMappingTransitionResolver.resolve(ImportStatus.SUBMITTED))
            .isEqualTo(ImportRunMappingTransition.REJECT)
    }

    @Test
    fun `resolve returns REJECT when the run is in progress`() {
        assertThat(ImportRunMappingTransitionResolver.resolve(ImportStatus.IN_PROGRESS))
            .isEqualTo(ImportRunMappingTransition.REJECT)
    }

    @Test
    fun `resolve returns REJECT when the run is already complete`() {
        assertThat(ImportRunMappingTransitionResolver.resolve(ImportStatus.COMPLETE))
            .isEqualTo(ImportRunMappingTransition.REJECT)
    }
}
