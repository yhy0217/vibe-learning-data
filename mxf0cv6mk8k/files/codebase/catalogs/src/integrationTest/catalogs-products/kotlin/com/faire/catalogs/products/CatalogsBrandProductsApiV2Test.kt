package com.faire.catalogs.products

import com.faire.address.Country
import com.faire.api.isBadRequest
import com.faire.api.isNotFound
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.inventory.api.ProductInventoryStatus
import com.faire.catalogs.persistence.entities.DbCatalogProductInventorySignals
import com.faire.catalogs.persistence.replicated.entities.DbProductCertificationTable
import com.faire.catalogs.products.certifications.applyBulkUSMCACertification
import com.faire.catalogs.products.endpoint.GetBrandProductForEditorAction
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test.inventory.updateOnHandInventory
import com.faire.catalogs.test.users.AdminUserTester
import com.faire.common.TokenType.PRODUCT
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.product.ProductBuilder
import com.faire.product.getDefaultOption
import com.faire.proto.data.InventoryQuantity.Type.UNTRACKED
import com.faire.proto.data.Product
import com.faire.proto.data.ProductCertificationType
import com.faire.proto.products.ReplaceProductCertificationsRequest
import com.faire.test.RunJobs
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatNoException
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import com.faire.proto.product.ProductInventoryStatus as ProtoProductInventoryStatus

private const val INVALID_PRODUCT_TOKEN = "[object Object]"

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class CatalogsBrandProductsApiV2Test {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var dbInventorySignalsFactory: DbCatalogProductInventorySignals.Factory

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var adminUserTesterFactory: AdminUserTester.Factory

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var transactor: Transactor

    private lateinit var brand: BrandEvent
    private lateinit var brandUser: BrandUserTester
    private lateinit var product: Product

    @BeforeEach
    fun setUp() {
        brand = brandBuilderProvider.get().build()
        brandUser = brandUserTesterFactory.signUp(brand)
        product = productBuilderProvider.get().build(brand)
    }

    @Test
    fun `admin not impersonating can read products from any brands`() {
        val adminUser = adminUserTesterFactory.create()
        val anotherBrand = brandBuilderProvider.get().build()
        val anotherBrandProduct = productBuilderProvider.get().build(anotherBrand)

        assertThatNoException().isThrownBy {
            adminUser.getBrandProductResponse(product.token!!.toToken())
            adminUser.getBrandProductResponse(anotherBrandProduct.token!!.toToken())
        }
    }

    @Test
    fun `admin editing as brand can read products from any brands`() {
        val adminUser = adminUserTesterFactory.create()
        val anotherBrand = brandBuilderProvider.get().build()
        val anotherBrandProduct = productBuilderProvider.get().build(anotherBrand)

        adminUser.editingAsBrand(brand) {
            assertThatNoException().isThrownBy {
                adminUser.getBrandProductResponse(product.token!!.toToken())
                adminUser.getBrandProductResponse(anotherBrandProduct.token!!.toToken())
            }
        }
    }

    @Test
    fun `admin impersonating brand cannot find product owned by another brand not being impersonated`() {
        val anotherBrand = brandBuilderProvider.get().build()
        val impersonatedAnotherBrandUser = adminUserTesterFactory.create().impersonate(anotherBrand)

        assertThatThrownBy {
            impersonatedAnotherBrandUser.getBrandProductResponse(product.token!!.toToken())
        }.isNotFound("Product not found")
    }

    @Test
    fun `brand cannot find another brand's product`() {
        val anotherBrand = brandBuilderProvider.get().build()
        val anotherBrandUser = brandUserTesterFactory.signUp(anotherBrand)

        assertThatThrownBy {
            anotherBrandUser.getBrandProductResponse(product.token!!.toToken())
        }.isNotFound("Product not found")
    }

    @Test
    fun `brand product for editor rejects an invalid product token`() {
        assertThatThrownBy {
            brandUser.action<GetBrandProductForEditorAction>().getProduct(
                productToken = INVALID_PRODUCT_TOKEN,
                includeInactivePrepacks = null,
                overrideLanguage = null,
                includeTranslationOverrides = null,
            )
        }.isBadRequest("$INVALID_PRODUCT_TOKEN is not a valid PRODUCT token")
    }

    @Test
    @RunJobs
    fun `can get on hand, committed and available inventory quantities`() {
        val product = productBuilderProvider.get().setUnitMultiplier(1).build(brand)
        val productOptionToken = product.getDefaultOption().token!!

        val inventoryQuantities1 = brandUser.getBrandProductResponse(product.token!!.toToken())
            .productOptionInventoryQuantities[productOptionToken]
        with(inventoryQuantities1!!) {
            assertThat(onHandQuantity!!.type).isEqualTo(UNTRACKED)
            assertThat(committedQuantity!!.quantity).isEqualTo(0)
            assertThat(availableQuantity!!.type).isEqualTo(UNTRACKED)
        }

        brandUser.updateOnHandInventory(product, 20)

        val inventoryQuantities2 = brandUser.getBrandProductResponse(product.token!!.toToken())
            .productOptionInventoryQuantities[productOptionToken]
        with(inventoryQuantities2!!) {
            assertThat(onHandQuantity!!.quantity).isEqualTo(20)
            assertThat(committedQuantity!!.quantity).isEqualTo(0)
            assertThat(availableQuantity!!.quantity).isEqualTo(20)
        }
    }

    @Test
    fun `returns inventory signals when the product has a signal row`() {
        transactor.callPrimary { session ->
            dbInventorySignalsFactory.create(
                session = session,
                productToken = product.token!!.toToken(),
                inventoryStatus = ProductInventoryStatus.LOW_STOCK,
                isSellingFast = true,
            )
        }

        val response = brandUser.getBrandProductResponse(product.token!!.toToken())

        with(response.signals!!) {
            assertThat(inventoryStatus).isEqualTo(ProtoProductInventoryStatus.LOW_STOCK)
            assertThat(isSellingFast).isTrue()
        }
    }

    @Test
    fun `returns no inventory signals when the product has no signal row`() {
        val response = brandUser.getBrandProductResponse(product.token!!.toToken())

        assertThat(response.signals).isNull()
    }

    @Test
    fun `suppresses LOW_STOCK signal for a product that allows sales when out of stock`() {
        val oversellableProduct = productBuilderProvider.get().setAllowSalesWhenOutOfStock(true).build(brand)
        transactor.callPrimary { session ->
            dbInventorySignalsFactory.create(
                session = session,
                productToken = oversellableProduct.token!!.toToken(),
                inventoryStatus = ProductInventoryStatus.LOW_STOCK,
                isSellingFast = false,
            )
        }

        val response = brandUser.getBrandProductResponse(oversellableProduct.token!!.toToken())

        assertThat(response.signals).isNull()
    }

    @Test
    @RunJobs
    fun `can bulk USMCA certify products`() {
        val canProduct = productBuilderProvider.get().setMadeInCountry(Country.CAN).build(brand)
        val usProduct = productBuilderProvider.get().setMadeInCountry(Country.USA).build(brand)
        val mexProduct = productBuilderProvider.get().setMadeInCountry(Country.MEX).build(brand)
        val chnProduct = productBuilderProvider.get().setMadeInCountry(Country.CHN).build(brand)
        val noCountryProduct = productBuilderProvider.get().setMadeInCountry(null).build(brand)

        brandUser.applyBulkUSMCACertification(brand.token)

        val certifications = transactor.callPrimary { session ->
            session.withoutIndexChecking {
                createYawnCriteria(DbProductCertificationTable) { cert ->
                    addEq(cert.certificationType, ProductCertificationType.USMCA)
                    addIsNull(cert.deletedAt)
                }.list()
            }
        }

        // Should have exactly 3 certifications (US, Canada, Mexico)
        assertThat(certifications).hasSize(3)

        val certifiedProductTokens = certifications.mapToSet { it.productToken }
        assertThat(certifiedProductTokens).containsExactlyInAnyOrder(
            usProduct.token!!.toToken<PRODUCT>(),
            canProduct.token!!.toToken<PRODUCT>(),
            mexProduct.token!!.toToken<PRODUCT>(),
        )

        // Verify Chinese and no-country products were not certified
        assertThat(certifiedProductTokens).doesNotContain(
            chnProduct.token!!.toToken<PRODUCT>(),
            noCountryProduct.token!!.toToken<PRODUCT>(),
        )
    }

    @Test
    fun `can replace product certifications`() {
        val productWithCountry = productBuilderProvider.get().setMadeInCountry(Country.USA).build(brand)
        val productToken = productWithCountry.token!!.toToken<PRODUCT>()

        val addRequest = ReplaceProductCertificationsRequest(
            certifications = listOf(ProductCertificationType.USMCA),
        )

        brandUser.replaceProductCertifications(
            brandToken = brand.token,
            productToken = productToken,
            request = addRequest,
        )

        val afterAdd = brandUser.getProductCertifications(brand.token, productToken)
        assertThat(afterAdd.certifications).containsExactly(ProductCertificationType.USMCA)

        val removeRequest = ReplaceProductCertificationsRequest(
            certifications = listOf(),
        )

        brandUser.replaceProductCertifications(
            brandToken = brand.token,
            productToken = productToken,
            request = removeRequest,
        )

        val afterRemove = brandUser.getProductCertifications(brand.token, productToken)
        assertThat(afterRemove.certifications).isEmpty()
    }
}
