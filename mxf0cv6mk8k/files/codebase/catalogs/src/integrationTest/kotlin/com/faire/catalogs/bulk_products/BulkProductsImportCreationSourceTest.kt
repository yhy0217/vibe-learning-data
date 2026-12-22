package com.faire.catalogs.bulk_products

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CASE_QUANTITY
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.MINIMUM_ORDER_QUANTITY
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.MIN_ORDER_QUANTITY_TYPE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_DESCRIPTION
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_NAME
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_TYPE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.STATUS_V2
import com.faire.catalogs.persistence.entities.DbCatalogProductCreationSourceTable
import com.faire.catalogs.persistence.entities.DbCatalogProductOptionCreationSourceTable
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.product.ProductCreationSource
import com.faire.proto.data.Product
import com.faire.proto.data.Product.CreatedWith.BRAND_PORTAL_MULTIPLE_PRODUCTS
import com.faire.taxonomy.DefaultTaxonomyTypeTestUtil
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val BLANKET = "Blanket"
private const val BABY_YODA_ROBE = "Baby Yoda Robe"

@MiskTest(startService = true)
@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class BulkProductsImportCreationSourceTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var bulkProductsTestBrandUsers: BulkProductsTestBrandUsers

    @Inject
    private lateinit var bulkImportRunResults: BulkImportRunResults

    @Inject
    private lateinit var defaultTaxonomyTypeTestUtil: DefaultTaxonomyTypeTestUtil

    @Inject
    private lateinit var transactor: Transactor

    private lateinit var brandUser: BrandUserTester

    @BeforeEach
    fun setUp() {
        defaultTaxonomyTypeTestUtil.getOrCreateTaxonomyTypeByEnglishName(BLANKET)
        brandUser = bulkProductsTestBrandUsers.signUpActivatedBrandUser()
    }

    @Test
    @RunJobs
    fun `product source is recorded when uploaded by the brand`() {
        val product = bulkImportRunResults.submit(
            brandUser,
            listOf(
                mapOf(
                    STATUS_V2 to "Draft",
                    PRODUCT_NAME to BABY_YODA_ROBE,
                    PRODUCT_TYPE to BLANKET,
                    PRODUCT_DESCRIPTION to "Has furry collar",
                    CASE_QUANTITY to "6",
                    MINIMUM_ORDER_QUANTITY to "18",
                    MIN_ORDER_QUANTITY_TYPE to "Case Pack",
                ),
            ),
        ).product(BABY_YODA_ROBE)

        val expected = ProductCreationSource(
            createdBy = Product.CreatedBy.BRAND,
            createdByUserToken = brandUser.userToken,
            createdWith = BRAND_PORTAL_MULTIPLE_PRODUCTS,
        )
        transactor.callPrimaryReadOnly { session ->
            val productSource = session.createYawnCriteria(DbCatalogProductCreationSourceTable) { sources ->
                addEq(sources.productToken, product.token!!.toToken<PRODUCT>())
            }.uniqueResult()?.toProto()
            val optionSource = session.createYawnCriteria(DbCatalogProductOptionCreationSourceTable) { sources ->
                addEq(sources.productOptionToken, product.options.single().token!!.toToken<PRODUCT_OPTION>())
            }.uniqueResult()?.toProto()
            assertThat(productSource).isEqualTo(expected)
            assertThat(optionSource).isEqualTo(expected)
        }
    }
}
