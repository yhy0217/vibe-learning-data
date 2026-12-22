package com.faire.catalogs.products.certifications

import com.faire.address.Country
import com.faire.api.isForbidden
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.replicated.entities.DbProductCertificationTable
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.product.ProductBuilder
import com.faire.proto.data.ProductCertificationType
import com.faire.test.RunJobs
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class BulkUSMCAProductCertificationActionTest {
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

    private lateinit var brandUserTester: BrandUserTester
    private lateinit var brand: BrandEvent
    private lateinit var brandToken: Token<BRAND>

    @BeforeEach
    fun setUp() {
        brand = brandBuilderProvider.get().build()
        brandUserTester = brandUserTesterFactory.signUp(brand)
        brandToken = brand.token
    }

    @Test
    @RunJobs
    fun `brand cannot bulk-apply USMCA certifications to another brand`() {
        val otherBrand = brandBuilderProvider.get().build()
        val otherBrandProduct = productBuilderProvider.get().setMadeInCountry(Country.USA).build(otherBrand)

        assertThatThrownBy {
            brandUserTester.applyBulkUSMCACertification(otherBrand.token)
        }.isForbidden()

        assertThat(activeUsmcaCertifications(otherBrandProduct.token!!.toToken())).isEmpty()
    }

    @Test
    @RunJobs
    fun `brand can bulk-apply USMCA certifications to its own products`() {
        val product = productBuilderProvider.get().setMadeInCountry(Country.USA).build(brand)

        brandUserTester.applyBulkUSMCACertification(brandToken)

        assertThat(activeUsmcaCertifications(product.token!!.toToken())).hasSize(1)
    }

    private fun activeUsmcaCertifications(productToken: Token<PRODUCT>) =
        transactor.callPrimary { session ->
            session.createYawnCriteria(DbProductCertificationTable) { cert ->
                addEq(cert.productToken, productToken)
                addEq(cert.certificationType, ProductCertificationType.USMCA)
                addIsNull(cert.deletedAt)
            }.list()
        }
}
