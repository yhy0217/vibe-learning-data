package com.faire.product

import com.faire.brand.BackendBrandBulkProductsModule
import com.faire.brand.admin.createProductsFromUploadedCsv
import com.faire.common.toInputStream
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.documents.uploadDocument
import com.faire.proto.data.Brand
import com.faire.proto.data.CreateProductsFromUploadedCsvRequest
import com.faire.proto.data.Product
import com.faire.proto.data.UserRole
import com.faire.test.BrandBuilder
import com.faire.test.FaireBackendTestRule
import com.faire.test.FaireTestRule
import com.faire.test.RunJobs
import com.faire.test.ShareInjectorByModule
import com.faire.users.AdminUserTester
import com.faire.users.BrandUserTester
import com.google.inject.Provider
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.junit.Before
import org.junit.Rule
import org.junit.Test

@TagProductArea(ProductArea.PRODUCTS)
@ShareInjectorByModule(moduleName = "ProductIntegrationTestModules", modules = [BackendBrandBulkProductsModule::class])
internal class ProductOptionCreationSourceTest {
    @get:Rule
    val rule: FaireTestRule = FaireBackendTestRule.Builder()
        .withRealEmailSender()
        .addOverrideModules(ProductIntegrationTestModules)
        .build()

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var productCreationSourceTestUtils: ProductCreationSourceTestUtils

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var adminUserTesterFactory: AdminUserTester.Factory

    private lateinit var brandUserTester: BrandUserTester
    private lateinit var brand: Brand

    @Before
    fun setUp() {
        brand = brandBuilderProvider.get().build()
        brandUserTester = brandUserTesterFactory.signUp(brand.token!!)
    }

    @Test
    @RunJobs
    fun `product created by BPO with RETAILER role has createdBy = BPO`() {
        val makerEditorUser = adminUserTesterFactory.createWithMultipleRole(
            roles = listOf(
                UserRole.RETAILER,
                UserRole.MAKER_EDITOR,
            ),
            emailAddress = "bpo@hugotech.com",
        )
        val uploadSummary = makerEditorUser.uploadDocument(
            "products.csv",
            """
      Product Name,Active,Wholesale Price,Retail Price,Case Size
      Candle,False,$6.00,$11.99,2
            """.trimIndent().toInputStream(),
        )
        makerEditorUser.createProductsFromUploadedCsv(
            brand.token!!,
            CreateProductsFromUploadedCsvRequest(fileName = uploadSummary.fileName),
        )
        val productToken = brandUserTester.allProducts.single().token!!
        assertThat(productCreationSourceTestUtils.findForProduct(productToken)!!.createdBy).isEqualTo(Product.CreatedBy.BPO)
    }
}
