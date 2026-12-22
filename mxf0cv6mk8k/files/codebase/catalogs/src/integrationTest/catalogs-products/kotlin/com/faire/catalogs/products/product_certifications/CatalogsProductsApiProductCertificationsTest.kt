package com.faire.catalogs.products.product_certifications

import com.faire.address.Country
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.queries.ProductCertificationQueries
import com.faire.catalogs.products.certifications.service.ProductCertificationsUpdater
import com.faire.catalogs.products.createProduct
import com.faire.catalogs.products.getProductCertifications
import com.faire.catalogs.products.replaceProductCertifications
import com.faire.catalogs.products.updateProduct
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.fieldmask.FieldMaskBuilder
import com.faire.core.protos.toBrandProductUpdate
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.proto.data.Product
import com.faire.proto.data.ProductCertificationType
import com.faire.proto.product.BrandProductUpdate
import com.faire.proto.products.ReplaceProductCertificationsRequest
import com.faire.test.RunJobs
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertNotNull

@MiskTest(startService = true)
@TagProductArea(ProductArea.SHIPPING)
internal class CatalogsProductsApiProductCertificationsTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var productCertificationsUpdater: ProductCertificationsUpdater

    private lateinit var brandUserTester: BrandUserTester
    private lateinit var brand: BrandEvent
    private lateinit var brandToken: Token<TokenType.BRAND>

    private lateinit var testProduct: Product
    private lateinit var testProductToken: Token<TokenType.PRODUCT>

    @BeforeEach
    fun setUp() {
        brand = brandBuilderProvider.get().build()
        brandToken = brand.token
        brandUserTester = brandUserTesterFactory.signUp(brand)
        testProduct = productBuilderProvider.get().setMadeInCountry(Country.CAN).build(brand)
        testProductToken = testProduct.token!!.toToken()
    }

    @Test
    fun `delete and restore product certification`() {
        // create a certification
        productCertificationsUpdater.updateProductCertifications(
            brandToken = brand.token,
            productToken = testProductToken,
            productCertifications = listOf(ProductCertificationType.USMCA),
        )

        val productCertification = transactor.callPrimaryReadOnly { session ->
            ProductCertificationQueries.findByProductToken(session, testProduct.token!!.toToken())
        }.single()

        with(productCertification) {
            assertThat(certificationType).isEqualTo(ProductCertificationType.USMCA)
            assertThat(deletedAt).isNull()
        }

        // delete the certification
        productCertificationsUpdater.updateProductCertifications(
            brandToken = brand.token,
            productToken = testProductToken,
            productCertifications = listOf(),
        )
        assertEmptyCertifications(testProductToken)

        val deletedProductCertification = transactor.callPrimaryReadOnly { session ->
            ProductCertificationQueries.findByProductToken(session, testProductToken)
        }.single()

        with(deletedProductCertification) {
            assertThat(certificationType).isEqualTo(ProductCertificationType.USMCA)
            assertThat(deletedAt).isNotNull()
        }

        // restore the certification
        productCertificationsUpdater.updateProductCertifications(
            brandToken = brand.token,
            productToken = testProductToken,
            productCertifications = listOf(ProductCertificationType.USMCA),
        )

        val restoredProductCertification = transactor.callPrimaryReadOnly { session ->
            ProductCertificationQueries.findByProductToken(session, testProductToken)
        }.single()

        with(restoredProductCertification) {
            assertThat(certificationType).isEqualTo(ProductCertificationType.USMCA)
            assertThat(deletedAt).isNull()
        }
    }

    @Test
    fun `cannot add USMCA certification for product not made in Canada, USA or Mexico`() {
        val productTemplate = productBuilderProvider.get().setMadeInCountry(Country.ESP).build(brand)
        val createRequest = productTemplate.toBrandProductUpdate().copy(
            token = null,
        )

        val createdProductToken =
            brandUserTester.createProduct(createRequest).product!!.token!!.toToken<TokenType.PRODUCT>()

        assertThatThrownBy {
            productCertificationsUpdater.updateProductCertifications(
                brandToken = brand.token,
                productToken = createdProductToken,
                productCertifications = listOf(ProductCertificationType.USMCA),
            )
        }.hasMessageContaining(
            "Attempted to add USMCA certification when madeInCountry is not a USMCA country!",
        )

        val productCertifications = transactor.callPrimaryReadOnly { session ->
            ProductCertificationQueries.findByProductToken(session, createdProductToken)
        }

        assertThat(productCertifications).isEmpty()
    }

    @Test
    fun `get product returns empty certifications by default`() {
        val productCertificationResponse = brandUserTester.getProductCertifications(brandToken, testProductToken)

        assertThat(productCertificationResponse.certifications).isEmpty()
    }

    @Test
    fun `get product returns certifications`() {
        val createProductRequest = testProduct.toBrandProductUpdate().copy(
            token = null,
        )

        val createdProductToken =
            brandUserTester.createProduct(createProductRequest).product!!.token!!.toToken<TokenType.PRODUCT>()

        productCertificationsUpdater.updateProductCertifications(
            brandToken = brand.token,
            productToken = createdProductToken,
            productCertifications = listOf(ProductCertificationType.USMCA),
        )

        assertUSMCACertification(createdProductToken)
    }

    @Test
    fun `get product does not return deleted certifications`() {
        val createProductRequest = testProduct.toBrandProductUpdate().copy(
            token = null,
        )

        val createdProductToken =
            brandUserTester.createProduct(createProductRequest).product!!.token!!.toToken<TokenType.PRODUCT>()

        // Add certification
        productCertificationsUpdater.updateProductCertifications(
            brandToken = brand.token,
            productToken = createdProductToken,
            productCertifications = listOf(ProductCertificationType.USMCA),
        )

        // Delete certification
        productCertificationsUpdater.updateProductCertifications(
            brandToken = brand.token,
            productToken = createdProductToken,
            productCertifications = listOf(),
        )

        assertEmptyCertifications(createdProductToken)
    }

    @Test
    @RunJobs
    fun `removes USMCA certification when madeInCountry updated to non-USMCA`() {
        // Create a USMCA-eligible product with USMCA certification directly at creation
        val initialProductTemplate = productBuilderProvider.get().setMadeInCountry(Country.USA).build(brand)
        val createRequest = initialProductTemplate.toBrandProductUpdate().copy(
            token = null,
        )
        val createdProductToken =
            brandUserTester.createProduct(createRequest).product!!.token!!.toToken<TokenType.PRODUCT>()
        productCertificationsUpdater.updateProductCertifications(
            brandToken = brand.token,
            productToken = createdProductToken,
            productCertifications = listOf(ProductCertificationType.USMCA),
        )

        assertUSMCACertification(createdProductToken)

        // Now update madeInCountry to a non-USMCA country
        val removeEligibilityUpdate = initialProductTemplate.toBrandProductUpdate().copy(
            token = createdProductToken.toString(),
            updateMask = FieldMaskBuilder<BrandProductUpdate>()
                .add(BrandProductUpdate::madeInCountry)
                .build(),
            madeInCountry = Country.CHN.iso3166alpha3.name,
        )

        brandUserTester.updateProduct(removeEligibilityUpdate)
        // RemoveProductUSMCACertificationJob runs on Product Update

        // USMCA certification should be soft-deleted and not returned by API
        assertEmptyCertifications(createdProductToken)

        // Verify at DB layer that the certification record exists but is deleted
        val productCertification = transactor.callPrimaryReadOnly { session ->
            ProductCertificationQueries.findByProductToken(session, createdProductToken)
        }.singleOrNull()

        assertNotNull(productCertification)

        assertThat(productCertification.certificationType).isEqualTo(ProductCertificationType.USMCA)
        assertThat(productCertification.deletedAt).isNotNull()
    }

    @Test
    fun `GET certifications - brand A cannot access productB via path with brand A token`() {
        // Create a second brand and product
        val brandB = brandBuilderProvider.get().build()
        val productB = productBuilderProvider.get().setMadeInCountry(Country.USA).build(brandB)
        val productBToken = productB.token!!.toToken<TokenType.PRODUCT>()

        // Try to access productB using brandA's session but brandA's token in path
        assertThatThrownBy {
            brandUserTester.getProductCertifications(brandToken, productBToken)
        }.hasMessageContaining("Product not found")
    }

    @Test
    fun `GET certifications - brand A cannot access productB via path with brand B token`() {
        // Create a second brand and product
        val brandB = brandBuilderProvider.get().build()
        val productB = productBuilderProvider.get().setMadeInCountry(Country.USA).build(brandB)
        val productBToken = productB.token!!.toToken<TokenType.PRODUCT>()
        val brandBToken = brandB.token

        // Try to access productB using brandA's session with brandB's token in path
        assertThatThrownBy {
            brandUserTester.getProductCertifications(brandBToken, productBToken)
        }.hasMessageContaining("Product not found")
    }

    @Test
    fun `PUT certifications - brand A cannot update productB via path with brand A token`() {
        // Create a second brand and product
        val brandB = brandBuilderProvider.get().build()
        val productB = productBuilderProvider.get().setMadeInCountry(Country.USA).build(brandB)
        val productBToken = productB.token!!.toToken<TokenType.PRODUCT>()

        val request = ReplaceProductCertificationsRequest(
            certifications = listOf(ProductCertificationType.USMCA),
        )

        // Try to update productB using brandA's session but brandA's token in path
        assertThatThrownBy {
            brandUserTester.replaceProductCertifications(brandToken, productBToken, request)
        }.hasMessageContaining("Product not found")
    }

    @Test
    fun `PUT certifications - brand A cannot update productB via path with brand B token`() {
        // Create a second brand and product
        val brandB = brandBuilderProvider.get().build()
        val productB = productBuilderProvider.get().setMadeInCountry(Country.USA).build(brandB)
        val productBToken = productB.token!!.toToken<TokenType.PRODUCT>()
        val brandBToken = brandB.token

        val request = ReplaceProductCertificationsRequest(
            certifications = listOf(ProductCertificationType.USMCA),
        )

        // Try to update productB using brandA's session with brandB's token in path
        assertThatThrownBy {
            brandUserTester.replaceProductCertifications(brandBToken, productBToken, request)
        }.hasMessageContaining("Product not found")
    }

    private fun assertUSMCACertification(
        productToken: Token<TokenType.PRODUCT>,
    ) {
        val certifications = brandUserTester.getProductCertifications(
            brandToken,
            productToken,
        )

        assertThat(certifications.certifications.single()).isEqualTo(ProductCertificationType.USMCA)
    }

    private fun assertEmptyCertifications(
        productToken: Token<TokenType.PRODUCT>,
    ) {
        val certifications = brandUserTester.getProductCertifications(
            brandToken,
            productToken,
        )

        assertThat(certifications.certifications).isEmpty()
    }
}
