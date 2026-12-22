package com.faire.catalogs.bulk_products.admin.product_csv.imports

import com.faire.catalogs.bulk_products.admin.product_csv.imports.service.DuplicateNamedActiveProductsValidator
import com.faire.catalogs.bulk_products.admin.product_csv.imports.service.ProductRowGroup
import com.faire.catalogs.bulk_products.admin.product_csv.imports.service.ProductRowParseData
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.csv.CsvResult
import com.faire.csv.rows.ParsedRow
import com.faire.csv.rows.Row
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState.DRAFT
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.Product.State.FOR_SALE
import com.faire.proto.data.Product.State.NOT_FOR_SALE
import com.faire.proto.data.ProductCsvError
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class DuplicateNamedActiveProductsValidatorTest {
    @MiskTestModule
    private val module = ProductCsvImportHelperTestModule

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var validator: DuplicateNamedActiveProductsValidator

    @Test
    fun `succeeds when no product with the same name exists`() {
        val brandToken = seedBrand()

        val result = validator.validate(rowGroup(name = "Vanilla Candle"), brandToken)

        assertThat(result).isEqualTo(CsvResult.Success<Unit, List<ProductCsvError>>(Unit))
    }

    @Test
    fun `fails when an active for-sale product with the same name already exists`() {
        val brandToken = seedBrand()
        seedForSaleProduct(brandToken, name = "Vanilla Candle")

        val result = validator.validate(rowGroup(name = "Vanilla Candle"), brandToken)

        assertThat(result).isEqualTo(
            CsvResult.Failure<Unit, List<ProductCsvError>>(
                listOf(
                    ProductCsvError(
                        type = ProductCsvError.Type.DUPLICATE_PRODUCT,
                        rowNumber = 1L,
                        description = "active product with name \"Vanilla Candle\" already exists, skipping",
                    ),
                ),
            ),
        )
    }

    @Test
    fun `succeeds when the row already has a token, since it is updating an existing product`() {
        val brandToken = seedBrand()
        seedForSaleProduct(brandToken, name = "Vanilla Candle")

        val result = validator.validate(rowGroup(name = "Vanilla Candle", token = "some-product-token"), brandToken)

        assertThat(result).isEqualTo(CsvResult.Success<Unit, List<ProductCsvError>>(Unit))
    }

    @Test
    fun `succeeds when the row is not active`() {
        val brandToken = seedBrand()
        seedForSaleProduct(brandToken, name = "Vanilla Candle")

        val result = validator.validate(rowGroup(name = "Vanilla Candle", active = false), brandToken)

        assertThat(result).isEqualTo(CsvResult.Success<Unit, List<ProductCsvError>>(Unit))
    }

    @Test
    fun `succeeds when the existing product with the same name is not for sale`() {
        val brandToken = seedBrand()
        seedProduct(brandToken, name = "Vanilla Candle", lifecycleState = DRAFT, expectedState = NOT_FOR_SALE)

        val result = validator.validate(rowGroup(name = "Vanilla Candle"), brandToken)

        assertThat(result).isEqualTo(CsvResult.Success<Unit, List<ProductCsvError>>(Unit))
    }

    @Test
    fun `succeeds when the existing product with the same name belongs to a different brand`() {
        val brandToken = seedBrand()
        val otherBrandToken = seedBrand()
        seedForSaleProduct(otherBrandToken, name = "Vanilla Candle")

        val result = validator.validate(rowGroup(name = "Vanilla Candle"), brandToken)

        assertThat(result).isEqualTo(CsvResult.Success<Unit, List<ProductCsvError>>(Unit))
    }

    private fun seedBrand(): Token<BRAND> = brandBuilderProvider.get().build().token

    private fun seedForSaleProduct(brandToken: Token<BRAND>, name: String) {
        seedProduct(brandToken, name = name, lifecycleState = PUBLISHED, expectedState = FOR_SALE)
    }

    private fun seedProduct(
        brandToken: Token<BRAND>,
        name: String,
        lifecycleState: Product.LifecycleState,
        expectedState: Product.State,
    ) {
        val product = productBuilderProvider.get()
            .setName(name)
            .setLifecycleState(lifecycleState)
            .build(brandToken)
        val seededState = transactor.callPrimaryReadOnly { session ->
            ProductQueries.findByToken(session, product.token!!.toToken()).states.state
        }
        assertThat(seededState).isEqualTo(expectedState)
    }

    private fun rowGroup(
        name: String,
        active: Boolean = true,
        token: String? = null,
    ): ProductRowGroup {
        return ProductRowGroup(
            listOf(
                ParsedRow(
                    row = Row(cells = listOf(), number = 1),
                    data = ProductRowParseData(token = token, name = name, active = active),
                ),
            ),
        )
    }
}
