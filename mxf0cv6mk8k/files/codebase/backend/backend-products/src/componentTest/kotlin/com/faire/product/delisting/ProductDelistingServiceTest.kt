package com.faire.product.delisting

import com.faire.brand.BrandDbSeeder
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.USER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.email.EmailSender
import com.faire.email.EmailTemplate.BRAND_PRODUCTS_DELISTED
import com.faire.email.FakeEmailSender
import com.faire.email.LocalOutgoingEmailSender
import com.faire.email.OutgoingEmailSender
import com.faire.persistence.Transactor
import com.faire.product.FakeOwningBrandCache
import com.faire.product.OwningBrandCache
import com.faire.product.ProductComponentTestFixture
import com.faire.product.safety.DbBackendAdminDelistedProduct
import com.faire.proto.product_delisting.DelistedProduct
import com.faire.proto.product_delisting.DelistedProduct.Reason.MISPRICED_RESOLD_PRODUCT
import com.faire.proto.product_delisting.DelistedProduct.Reason.PRICING_VIOLATION
import com.faire.retailers.admin.DbAdminComment
import com.faire.test.BackendComponentTestRule
import com.faire.test.BackendDbInfraTestModule
import com.faire.test.misk.buildMiskTestModule
import com.faire.users.AdminDbSeeder
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val DELIST_COMMENT = "delisting test products"

@TagProductArea(ProductArea.PRODUCT_DELISTING)
@MiskTest(startService = true)
internal class ProductDelistingServiceTest {
    @MiskTestModule
    private val module = BackendComponentTestRule.Builder()
        .withEntities(
            DbBackendAdminDelistedProduct::class,
            DbAdminComment::class,
        )
        .addModules(BackendDbInfraTestModule)
        .addModules(
            object : KAbstractModule() {
                override fun configure() {
                    bind<OwningBrandCache>().to<FakeOwningBrandCache>()
                    bind<OutgoingEmailSender>().to<LocalOutgoingEmailSender>()
                    bind<EmailSender>().to<FakeEmailSender>()
                }
            },
        )
        .withClassUnderTest(ProductDelistingService::class)
        .buildMiskTestModule(ProductDelistingServiceTest::class)

    @Inject
    private lateinit var productDelistingService: ProductDelistingService

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var brandDbSeeder: BrandDbSeeder

    @Inject
    private lateinit var adminDbSeeder: AdminDbSeeder

    @Inject
    private lateinit var owningBrandCache: FakeOwningBrandCache

    @Inject
    private lateinit var emailSender: FakeEmailSender

    private lateinit var brandToken: Token<BRAND>
    private lateinit var adminUserToken: Token<USER>

    @BeforeEach
    fun setup() {
        brandToken = brandDbSeeder.seed()
        adminUserToken = adminDbSeeder.seed()
    }

    @Test
    fun `pricing violation delisting delists products without emailing the brand`() {
        val productTokens = setOf(seedProduct(), seedProduct())

        delistProducts(productTokens, PRICING_VIOLATION)

        assertThat(getDelistReasonByProductToken()).isEqualTo(productTokens.associateWith { PRICING_VIOLATION })
        assertThat(emailSender.sentNow).isEmpty()
    }

    @Test
    fun `mispriced resold product delisting emails the brand`() {
        val productTokens = setOf(seedProduct())

        delistProducts(productTokens, MISPRICED_RESOLD_PRODUCT)

        assertThat(getDelistReasonByProductToken()).isEqualTo(productTokens.associateWith { MISPRICED_RESOLD_PRODUCT })
        with(emailSender.sentNow.single()) {
            assertThat(template).isEqualTo(BRAND_PRODUCTS_DELISTED)
            assertThat(toBrand).isEqualTo(brandToken)
        }
    }

    private fun delistProducts(productTokens: Set<Token<PRODUCT>>, delistReason: DelistedProduct.Reason) {
        productDelistingService.bulkDelistProducts(
            productTokens = productTokens,
            brandToken = brandToken,
            delistingUserToken = adminUserToken,
            delistReason = delistReason,
            comment = DELIST_COMMENT,
            shouldValidateBatchSize = true,
            partialReportingParty = null,
            shouldValidateNotDelisted = true,
        )
    }

    private fun seedProduct(): Token<PRODUCT> {
        val productToken = transactor.callPrimary { session ->
            ProductComponentTestFixture.create(session = session, brandToken = brandToken).token
        }
        owningBrandCache.setOwningBrand(productToken, brandToken)
        return productToken
    }

    private fun getDelistReasonByProductToken(): Map<Token<PRODUCT>, DelistedProduct.Reason> {
        return transactor.callReplicaReadOnly { session ->
            AdminDelistedProductQueries.findPaginatedDelistedProductsForBrand(
                session = session,
                brandToken = brandToken,
                pageNumber = 1,
                pageSize = 100,
            ).results.associate { it.productToken to it.delistReason }
        }
    }
}
