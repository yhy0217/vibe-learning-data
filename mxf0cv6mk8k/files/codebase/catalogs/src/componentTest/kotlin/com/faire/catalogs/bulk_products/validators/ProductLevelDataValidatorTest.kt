package com.faire.catalogs.bulk_products.validators

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.bulk_products.RecordingImportLogger
import com.faire.catalogs.bulk_products.service.ProductOrOptionData
import com.faire.catalogs.bulk_products.service.ProductOrOptionDataRow
import com.faire.catalogs.bulk_products.validators.service.ProductLevelDataValidator
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.product.ProductBuilder
import com.faire.proto.data.BulkProductImportRun.ImportType.BULK_UPLOADER
import com.faire.proto.data.Product
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private object ProductLevelDataValidatorTestModule : KAbstractModule() {
    override fun configure() {
        install(TestCatalogsAppModule)
    }
}

@MiskTest(startService = true)
@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class ProductLevelDataValidatorTest {
    @MiskTestModule
    private val module = ProductLevelDataValidatorTestModule

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var validator: ProductLevelDataValidator

    @Test
    fun `validateChunk fails and logs an error when the existing product has been soft deleted`() {
        val brandToken = brandBuilderProvider.get().build().token
        val deletedProductToken = productBuilderProvider.get()
            .setLifecycleState(Product.LifecycleState.SOFT_DELETED)
            .build(brandToken)
            .token!!
            .toToken<PRODUCT>()

        val row = rowFor(
            ProductOrOptionData(
                name = "Deleted Product",
                token = deletedProductToken.id,
                existingProduct = Product(token = deletedProductToken.id),
            ),
        )
        val logger = RecordingImportLogger()

        val result = validator.validateChunk(
            brandToken = brandToken,
            importType = BULK_UPLOADER,
            productOrOptionDataRows = listOf(row),
            logger = logger,
        )

        assertThat(result).isFalse()
        assertThat(logger.rowErrors).hasSize(1)
        assertThat(logger.rowErrors.single().first).containsExactly(row)
    }

    @Test
    fun `validateChunk succeeds when the existing product has not been deleted`() {
        val brandToken = brandBuilderProvider.get().build().token
        val activeProductToken = productBuilderProvider.get()
            .setLifecycleState(Product.LifecycleState.PUBLISHED)
            .build(brandToken)
            .token!!
            .toToken<PRODUCT>()

        val row = rowFor(
            ProductOrOptionData(
                name = "Active Product",
                token = activeProductToken.id,
                existingProduct = Product(token = activeProductToken.id),
            ),
        )

        val result = validator.validateChunk(
            brandToken = brandToken,
            importType = BULK_UPLOADER,
            productOrOptionDataRows = listOf(row),
            logger = RecordingImportLogger(),
        )

        assertThat(result).isTrue()
    }

    @Test
    fun `validateChunk succeeds for a new product with no existing product`() {
        val brandToken = brandBuilderProvider.get().build().token

        val row = rowFor(ProductOrOptionData(name = "Brand New Product"))

        val result = validator.validateChunk(
            brandToken = brandToken,
            importType = BULK_UPLOADER,
            productOrOptionDataRows = listOf(row),
            logger = RecordingImportLogger(),
        )

        assertThat(result).isTrue()
    }

    private fun rowFor(data: ProductOrOptionData): ProductOrOptionDataRow {
        return ProductOrOptionDataRow(rowNumber = 0, productOrOptionData = data, rowGroupHasErrors = false)
    }
}
