package com.faire.catalogs.products.product_certifications

import com.faire.address.Country
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.replicated.entities.DbProductCertification
import com.faire.catalogs.persistence.replicated.entities.DbProductCertificationTable
import com.faire.catalogs.products.BrandProductsUSMCACertificationJob
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.applyIfNotNull
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock.Companion.FAIRE_EPOCH
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.product.ProductBuilder
import com.faire.proto.data.Product
import com.faire.proto.data.ProductCertificationType
import com.faire.test.RunJobs
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS)
internal class BrandProductsUSMCACertificationJobHandlerTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var dbProductCertificationFactory: DbProductCertification.Factory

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
    fun `should certify only USMCA products when brand has mix of countries`() {
        // Create products with different made-in countries
        val usProduct = createProduct(Country.USA)
        val canadianProduct = createProduct(Country.CAN)
        val mexicanProduct = createProduct(Country.MEX)
        createProduct(Country.CHN)
        createProduct()

        // Run the job
        jobPublisher.publish(BrandProductsUSMCACertificationJob(brandToken))

        // Verify certifications were created only for USMCA products
        val certifications = transactor.callPrimary { session ->
            session.withoutIndexChecking {
                createYawnCriteria(DbProductCertificationTable) { cert ->
                    addEq(cert.certificationType, ProductCertificationType.USMCA)
                    addIsNull(cert.deletedAt)
                }.list()
            }
        }

        assertThat(certifications).hasSize(3)

        val certifiedProductTokens = certifications.mapToSet { it.productToken }
        assertThat(certifiedProductTokens).containsExactlyInAnyOrder(
            usProduct.token!!.toToken<PRODUCT>(),
            canadianProduct.token!!.toToken<PRODUCT>(),
            mexicanProduct.token!!.toToken<PRODUCT>(),
        )
    }

    @Test
    @RunJobs
    fun `should not duplicate certifications when some products already certified`() {
        // Create products
        val usProduct1 = createProduct(Country.USA)
        val usProduct2 = createProduct(Country.USA)
        val canadianProduct = createProduct(Country.CAN)
        val mexicanProduct = createProduct(Country.MEX)

        // Pre-certify some products
        transactor.callPrimary { session ->
            // Certify first US product
            dbProductCertificationFactory.create(
                session = session,
                productToken = usProduct1.token!!.toToken<PRODUCT>(),
                certificationType = ProductCertificationType.USMCA,
            )

            // Certify Canadian product
            dbProductCertificationFactory.create(
                session = session,
                productToken = canadianProduct.token!!.toToken<PRODUCT>(),
                certificationType = ProductCertificationType.USMCA,
            )
        }

        // Get initial certification count
        val initialCertificationCount = transactor.callPrimary { session ->
            session.withoutIndexChecking {
                createYawnCriteria(DbProductCertificationTable) { cert ->
                    addEq(cert.certificationType, ProductCertificationType.USMCA)
                    addIsNull(cert.deletedAt)
                }.rowCount()
            }
        }

        assertThat(initialCertificationCount).isEqualTo(2)

        // Run the job
        jobPublisher.publish(BrandProductsUSMCACertificationJob(brandToken))

        // Verify we only added certifications for uncertified products
        val finalCertifications = transactor.callPrimary { session ->
            session.createYawnCriteria(DbProductCertificationTable) { cert ->
                addIn(
                    cert.productToken,
                    listOf(
                        usProduct1.token!!.toToken<PRODUCT>(),
                        usProduct2.token!!.toToken<PRODUCT>(),
                        canadianProduct.token!!.toToken<PRODUCT>(),
                        mexicanProduct.token!!.toToken<PRODUCT>(),
                    ),
                )
                addEq(cert.certificationType, ProductCertificationType.USMCA)
                addIsNull(cert.deletedAt)
            }.list()
        }

        // Should have exactly 4 certifications total (no duplicates)
        assertThat(finalCertifications).hasSize(4)

        // Verify each product has exactly one certification
        val certificationCountByProduct = finalCertifications.groupBy { it.productToken }
        assertThat(certificationCountByProduct[usProduct1.token!!.toToken<PRODUCT>()]).hasSize(1)
        assertThat(certificationCountByProduct[usProduct2.token!!.toToken<PRODUCT>()]).hasSize(1)
        assertThat(certificationCountByProduct[canadianProduct.token!!.toToken<PRODUCT>()]).hasSize(1)
        assertThat(certificationCountByProduct[mexicanProduct.token!!.toToken<PRODUCT>()]).hasSize(1)
    }

    @Test
    @RunJobs
    fun `should handle deleted certifications correctly`() {
        // Create products
        val usProduct = createProduct(Country.USA)
        val canadianProduct = createProduct(Country.CAN)

        // Create a deleted certification for US product
        transactor.callPrimary { session ->
            val certification = dbProductCertificationFactory.create(
                session = session,
                productToken = usProduct.token!!.toToken<PRODUCT>(),
                certificationType = ProductCertificationType.USMCA,
            )
            certification.delete(session, FAIRE_EPOCH)
        }

        // Run the job
        jobPublisher.publish(BrandProductsUSMCACertificationJob(brandToken))

        // Verify new certifications were created for both products
        val activeCertifications = transactor.callPrimary { session ->
            session.createYawnCriteria(DbProductCertificationTable) { cert ->
                addIn(
                    cert.productToken,
                    listOf(
                        usProduct.token!!.toToken<PRODUCT>(),
                        canadianProduct.token!!.toToken<PRODUCT>(),
                    ),
                )
                addEq(cert.certificationType, ProductCertificationType.USMCA)
                addIsNull(cert.deletedAt)
            }.list()
        }

        // Should have 2 active certifications
        assertThat(activeCertifications).hasSize(2)
        assertThat(activeCertifications.filter { it.deletedAt == null }).hasSize(2)
    }

    private fun createProduct(country: Country? = null): Product {
        return productBuilderProvider.get()
            .applyIfNotNull(country) { setMadeInCountry(it) }
            .build(brand)
    }
}
