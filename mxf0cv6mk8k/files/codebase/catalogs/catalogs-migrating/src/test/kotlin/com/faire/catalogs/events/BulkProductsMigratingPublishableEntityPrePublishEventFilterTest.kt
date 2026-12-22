package com.faire.catalogs.events

import com.faire.catalogs.bulk_products.BulkProductsMigratingSourceEntity
import com.faire.catalogs.bulk_products.BulkProductsServiceSourceChecker
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.event.PrePublishEventFilterSubject
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class BulkProductsMigratingPublishableEntityPrePublishEventFilterTest {

    private lateinit var bulkProductsServiceSourceChecker: BulkProductsServiceSourceChecker

    @BeforeEach
    fun setUp() {
        bulkProductsServiceSourceChecker = mockk<BulkProductsServiceSourceChecker>(relaxed = true)
    }

    @Test
    fun `filter returns true if service is source of truth`() {
        every {
            bulkProductsServiceSourceChecker.isSourceForBrand(any())
        } returns true

        val filter = BulkProductsMigratingPublishableEntityPrePublishEventFilter(bulkProductsServiceSourceChecker)
        val entity = TestBulkProductsMigratingEntity(brandToken = "b_123".toToken())

        assertThat(filter.allowPublish(entity)).isTrue()
    }

    @Test
    fun `filter returns false if service is not source of truth`() {
        every {
            bulkProductsServiceSourceChecker.isSourceForBrand(any())
        } returns false

        val filter = BulkProductsMigratingPublishableEntityPrePublishEventFilter(bulkProductsServiceSourceChecker)
        val entity = TestBulkProductsMigratingEntity(brandToken = "b_123".toToken())

        assertThat(filter.allowPublish(entity)).isFalse()
    }

    @Test
    fun `filter returns true for non-bulk-products entity`() {
        every {
            bulkProductsServiceSourceChecker.isSourceForBrand(any())
        } returns false

        val filter = BulkProductsMigratingPublishableEntityPrePublishEventFilter(bulkProductsServiceSourceChecker)
        val entity = mockk<PrePublishEventFilterSubject>()

        assertThat(filter.allowPublish(entity)).isTrue()
    }

    private class TestBulkProductsMigratingEntity(
        override val brandToken: Token<BRAND>,
    ) : BulkProductsMigratingSourceEntity
}
