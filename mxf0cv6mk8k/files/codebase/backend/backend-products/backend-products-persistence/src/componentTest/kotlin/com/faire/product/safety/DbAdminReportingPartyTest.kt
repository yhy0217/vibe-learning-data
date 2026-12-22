package com.faire.product.safety

import com.faire.brand.BrandDbSeeder
import com.faire.brand.DbBasicBrandViewTable
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.USER
import com.faire.common.mapToSet
import com.faire.core.cache.WireAdapter
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.load
import com.faire.product.ProductComponentTestFixture
import com.faire.product.ProductQueries
import com.faire.proto.product_delisting.DelistedProduct
import com.faire.test.BackendComponentTestRule
import com.faire.test.BackendDbInfraTestModule
import com.faire.test.misk.buildMiskTestModule
import com.faire.users.AdminDbSeeder
import com.faire.users.BasicUserQueries
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_DELISTING)
@MiskTest(startService = true)
internal class DbAdminReportingPartyTest {
    @MiskTestModule
    private val module = BackendComponentTestRule.Builder()
        .withEntities(
            DbBackendAdminProductDelistingReportingParty::class,
            DbBackendAdminDelistedProduct::class,
        )
        .addModules(BackendDbInfraTestModule)
        .buildMiskTestModule(DbAdminReportingPartyTest::class)

    @Inject
    private lateinit var dbAdminReportingPartyFactory: DbBackendAdminProductDelistingReportingParty.Factory

    @Inject
    private lateinit var dbBackendAdminDelistedProductFactory: DbBackendAdminDelistedProduct.Factory

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var wireAdapter: WireAdapter

    @Inject
    private lateinit var brandDbSeeder: BrandDbSeeder

    @Inject
    private lateinit var adminDbSeeder: AdminDbSeeder

    private lateinit var brandToken: Token<BRAND>
    private lateinit var productToken: Token<PRODUCT>
    private lateinit var adminUserToken: Token<USER>

    @BeforeEach
    fun setup() {
        brandToken = brandDbSeeder.seed()
        productToken = seedProduct(brandToken)
        adminUserToken = adminDbSeeder.seed()
    }

    @Test
    fun `can create and persist admin reporting party`() {
        val reportingPartyName = "The Walt Disney Company"

        transactor.callPrimary { session ->
            val reportingParty = dbAdminReportingPartyFactory.create(
                session = session,
                name = reportingPartyName,
            )

            val retrievedReportingParty = session.createYawnCriteria(DbBackendAdminProductDelistingReportingPartyTable) { rp ->
                addEq(rp.token, reportingParty.token)
            }.uniqueResult()!!

            with(retrievedReportingParty) {
                assertThat(token).isNotNull()
                assertThat(name).isEqualTo(reportingPartyName)
                assertThat(version).isEqualTo(0)
                assertThat(createdAt).isNotNull()
                assertThat(updatedAt).isNotNull()
            }
        }
    }

    @Test
    fun `can wire admin reporting party to proto`() {
        val reportingPartyName = "Universal Pictures"

        val wireReportingParty = transactor.callPrimary { session ->
            val reportingParty = dbAdminReportingPartyFactory.create(
                session = session,
                name = reportingPartyName,
            )
            val retrievedReportingParty = session.createYawnCriteria(DbBackendAdminProductDelistingReportingPartyTable) { rp ->
                addEq(rp.token, reportingParty.token)
            }.uniqueResult()!!
            wireAdapter.toWire(retrievedReportingParty)
        }

        with(wireReportingParty) {
            assertThat(token).isNotNull()
            assertThat(name).isEqualTo(reportingPartyName)
        }
    }

    @Test
    fun `can query reporting party by token`() {
        val reportingPartyName = "Paramount Pictures"

        transactor.callPrimary { session ->
            val reportingParty = dbAdminReportingPartyFactory.create(
                session = session,
                name = reportingPartyName,
            )

            val retrievedReportingParty = session.createYawnCriteria(DbBackendAdminProductDelistingReportingPartyTable) { rp ->
                addEq(rp.token, reportingParty.token)
            }.uniqueResult()!!

            with(retrievedReportingParty) {
                assertThat(token).isEqualTo(reportingParty.token)
                assertThat(name).isEqualTo(reportingPartyName)
            }
        }
    }

    @Test
    fun `can associate reporting party with delisted product`() {
        val reportingPartyName = "Sony Pictures"

        transactor.callPrimary { session ->
            // Create reporting party
            val reportingParty = dbAdminReportingPartyFactory.create(
                session = session,
                name = reportingPartyName,
            )

            // Get required entities for delisted product
            val dbProduct = ProductQueries.findByToken(session, productToken)
            val dbBrand = session.createYawnCriteria(DbBasicBrandViewTable) { brand ->
                addEq(brand.token, brandToken)
            }.uniqueResult()!!
            val dbUser = BasicUserQueries.findByToken(session, adminUserToken)

            // Create delisted product with reporting party
            val delistedProduct = dbBackendAdminDelistedProductFactory.create(
                session = session,
                product = dbProduct,
                brand = dbBrand,
                delistReason = DelistedProduct.Reason.TRADEMARK_INFRINGEMENT,
                delistComment = "Reported by $reportingPartyName",
                delistedByUser = dbUser,
                reportingPartyToken = reportingParty.token,
            )

            // Verify the relationship works correctly
            val retrievedDelistedProduct = session.load(delistedProduct.id)
            val retrievedReportingParty = session.createYawnCriteria(DbBackendAdminProductDelistingReportingPartyTable) { rp ->
                addEq(rp.token, reportingParty.token)
            }.uniqueResult()!!

            with(retrievedDelistedProduct) {
                assertThat(reportingPartyToken).isNotNull()
                assertThat(reportingPartyToken).isEqualTo(retrievedReportingParty.token)
            }

            // Verify lazy loading works
            assertThat(retrievedReportingParty.name).isEqualTo(reportingPartyName)
        }
    }

    @Test
    fun `one reporting party can be associated with multiple delisted products`() {
        val reportingPartyName = "Fox Film Corporation"

        val secondBrandToken = brandDbSeeder.seed()
        // Create second product for testing multiple associations
        val secondProductToken = seedProduct(secondBrandToken)

        transactor.callPrimary { session ->
            // Create one reporting party
            val reportingParty = dbAdminReportingPartyFactory.create(
                session = session,
                name = reportingPartyName,
            )

            // Get required entities
            val dbProduct1 = ProductQueries.findByToken(session, productToken)
            val dbProduct2 = ProductQueries.findByToken(session, secondProductToken)
            val dbBrand = session.createYawnCriteria(DbBasicBrandViewTable) { brand ->
                addEq(brand.token, brandToken)
            }.uniqueResult()!!
            val dbUser = BasicUserQueries.findByToken(session, adminUserToken)

            // Create first delisted product
            dbBackendAdminDelistedProductFactory.create(
                session = session,
                product = dbProduct1,
                brand = dbBrand,
                delistReason = DelistedProduct.Reason.COPYRIGHT_INFRINGEMENT,
                delistComment = "First product reported by $reportingPartyName",
                delistedByUser = dbUser,
                reportingPartyToken = reportingParty.token,
            )

            // Create second delisted product with same reporting party
            dbBackendAdminDelistedProductFactory.create(
                session = session,
                product = dbProduct2,
                brand = dbBrand,
                delistReason = DelistedProduct.Reason.MISPRICED_RESOLD_PRODUCT,
                delistComment = "Second product reported by $reportingPartyName",
                delistedByUser = dbUser,
                reportingPartyToken = reportingParty.token,
            )

            // Verify both products are associated with the same reporting party token
            val retrievedReportingParty = session.createYawnCriteria(DbBackendAdminProductDelistingReportingPartyTable) { rp ->
                addEq(rp.token, reportingParty.token)
            }.uniqueResult()!!
            val delistedProducts = session.createYawnCriteria(DbBackendAdminDelistedProductTable) { delistedProduct ->
                addEq(delistedProduct.reportingPartyToken, retrievedReportingParty.token)
            }.list()

            assertThat(delistedProducts).hasSize(2)

            for (delistedProduct in delistedProducts) {
                assertThat(delistedProduct.reportingPartyToken).isNotNull()
                assertThat(delistedProduct.reportingPartyToken).isEqualTo(retrievedReportingParty.token)
            }

            // Verify products are different
            val productTokens = delistedProducts.mapToSet { it.productToken }
            assertThat(productTokens).containsExactlyInAnyOrder(productToken, secondProductToken)
        }
    }

    @Test
    fun `delisted product can exist without reporting party`() {
        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, productToken)
            val dbBrand = session.createYawnCriteria(DbBasicBrandViewTable) { brand ->
                addEq(brand.token, brandToken)
            }.uniqueResult()!!
            val dbUser = BasicUserQueries.findByToken(session, adminUserToken)

            val delistedProduct = dbBackendAdminDelistedProductFactory.create(
                session = session,
                product = dbProduct,
                brand = dbBrand,
                delistReason = DelistedProduct.Reason.COPYRIGHT_INFRINGEMENT,
                delistComment = "Self-reported by brand",
                delistedByUser = dbUser,
            )

            val retrievedDelistedProduct = session.load(delistedProduct.id)

            with(retrievedDelistedProduct) {
                assertThat(reportingPartyToken).isNull()
                assertThat(delistComment).isEqualTo("Self-reported by brand")
            }
        }
    }

    private fun seedProduct(brandToken: Token<BRAND>): Token<PRODUCT> = transactor.callPrimary { session ->
        ProductComponentTestFixture.create(session = session, brandToken = brandToken).token
    }
}
