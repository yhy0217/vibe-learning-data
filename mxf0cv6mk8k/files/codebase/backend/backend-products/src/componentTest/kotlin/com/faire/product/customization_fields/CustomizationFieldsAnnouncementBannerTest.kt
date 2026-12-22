package com.faire.product.customization_fields

import com.faire.brand.BrandDbSeeder
import com.faire.brand.DbBrand
import com.faire.brand.homepage_banners.DbBrandHomepageNotification
import com.faire.catalogs.products.ProductCustomizationEvent
import com.faire.catalogs.products.createProduct
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.event.ServiceEventFixture
import com.faire.core.event.ServiceEventFixtureModule
import com.faire.core.inject.ActionScoper
import com.faire.core.localization.SeededLocaleKeyModule
import com.faire.core.localization.TestStringTranslatorModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.EmptyOptionalBrandTokenModule
import com.faire.core.session.withBrandToken
import com.faire.persistence.Transactor
import com.faire.product.DbBackendProduct
import com.faire.product.DbBackendProductCustomization
import com.faire.product.ProductCustomizationDbSeeder
import com.faire.product.ProductQueries
import com.faire.product.TestBackendProductEventConsumerModule
import com.faire.products.inventory.InventoryQuantity
import com.faire.proto.brand.homepage_banners.BrandHomepageBanner
import com.faire.proto.data.FaireIcon
import com.faire.proto.data.Product
import com.faire.proto.data.ProductCustomizationTypeEnum
import com.faire.test.BackendComponentTestRule
import com.faire.test.BackendDbInfraTestModule
import com.faire.test.misk.buildMiskTestModule
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_EDITOR)
@MiskTest(startService = true)
internal class CustomizationFieldsAnnouncementBannerTest {
    @MiskTestModule
    private val module = BackendComponentTestRule.Builder()
        .withEntities(
            DbBrand::class,
            DbBrandHomepageNotification::class,
            DbBackendProduct::class,
            DbBackendProductCustomization::class,
        )
        .addModules(
            BackendDbInfraTestModule,
            SeededLocaleKeyModule,
            EmptyOptionalBrandTokenModule,
            TestBackendProductEventConsumerModule,
            ServiceEventFixtureModule,
        )
        .withAdditionalDependencies(BrandDbSeeder::class, ProductCustomizationDbSeeder::class)
        .withClassUnderTest(CustomizationFieldsAnnouncementBanner::class)
        .addOverrideModules(TestStringTranslatorModule)
        .buildMiskTestModule(CustomizationFieldsAnnouncementBannerTest::class)

    @Inject
    private lateinit var actionScoper: ActionScoper

    @Inject
    private lateinit var banner: CustomizationFieldsAnnouncementBanner

    @Inject
    private lateinit var brandDbSeeder: BrandDbSeeder

    @Inject
    private lateinit var productCustomizationDbSeeder: ProductCustomizationDbSeeder

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var transactor: Transactor

    @Test
    fun `banner is shown for a brand without live customizable products`() {
        val brandToken = brandDbSeeder.seed()

        with(notificationContent(brandToken)!!) {
            assertThat(title).isEqualTo(
                "Sell custom products on Faire, now easier than ever to list, manage, and fulfill",
            )
            assertThat(bodyText).isEqualTo(
                "You can now add and update custom products in bulk, collect details with custom fields for " +
                    "file upload, list of options (like colors and fonts), and text, and set lead times specific " +
                    "to custom products.",
            )
            assertThat(cta).isEqualTo("Learn more")
            assertThat(ctaUrl).isEqualTo("/support/articles/57331570233371")
            assertThat(isCtaTargetNewTab).isTrue()
            assertThat(icon!!.type).isEqualTo(FaireIcon.Type.INFORMATION)
            assertThat(richTextEntities).isEmpty()
        }
    }

    @Test
    fun `banner is shown when the brand has a live customizable product`() {
        val brandToken = brandDbSeeder.seed()
        val productToken = seedPublishedProduct(brandToken = brandToken)
        productCustomizationDbSeeder.seed(productToken)

        assertThat(existsActiveOnPublishedProductByBrandToken(brandToken)).isTrue()
        with(notificationContent(brandToken)!!) {
            assertThat(title).isEqualTo("New for custom products: Add more fields and custom lead times")
            assertThat(bodyText).isEqualTo(
                "Update your listings with up to 5 fields, including file uploads for logos and images, " +
                    "lists of options, and text. Then, set a custom lead time so retailers know when to expect " +
                    "their order.",
            )
            assertThat(cta).isEqualTo("Try it out")
            assertThat(ctaUrl).isEqualTo(
                "/brand-portal/my-shop/products?facnt=${brandToken.id}&filters=CUSTOMIZABLE:EQUAL_TO:TRUE",
            )
            assertThat(isCtaTargetNewTab).isFalse()
            assertThat(richTextEntities).isEmpty()
        }
    }

    @Test
    fun `existsActiveOnPublishedProductByBrandToken is false when the only customization is inactive`() {
        val brandToken = brandDbSeeder.seed()
        val productToken = seedPublishedProduct(brandToken = brandToken)
        transactor.callPrimary { session ->
            val customization = DbBackendProductCustomization(
                ProductQueries.findByToken(session, productToken),
            )
            customization.sync(
                ProductCustomizationEvent(
                    token = customization.token,
                    version = 0,
                    productToken = productToken,
                    brandToken = brandToken,
                    type = ProductCustomizationTypeEnum.CustomizationType.TEXT,
                    required = false,
                    minOrderQuantity = InventoryQuantity.Quantity(1),
                    instructions = "",
                    retailerInputMaxChars = 255,
                    active = false,
                    localizedData = listOf(),
                    additionalChargeAmount = listOf(),
                ),
            )
            session.save(customization)
        }

        assertThat(existsActiveOnPublishedProductByBrandToken(brandToken)).isFalse()
    }

    @Test
    fun `existsActiveOnPublishedProductByBrandToken is false when the product is not published`() {
        val brandToken = brandDbSeeder.seed()
        val productToken = serviceEventFixture.createProduct(
            brandToken = brandToken,
            lifecycleState = Product.LifecycleState.DRAFT,
        ).token
        productCustomizationDbSeeder.seed(productToken)

        assertThat(existsActiveOnPublishedProductByBrandToken(brandToken)).isFalse()
    }

    @Test
    fun `banner is not shown after it has been dismissed`() {
        val brandToken = brandDbSeeder.seed()
        assertThat(notificationContent(brandToken)).isNotNull()

        actionScoper.withBrandToken(brandToken) { banner.dismissNotification() }

        assertThat(notificationContent(brandToken)).isNull()
    }

    private fun seedPublishedProduct(brandToken: Token<BRAND>): Token<PRODUCT> {
        return serviceEventFixture.createProduct(
            brandToken = brandToken,
            lifecycleState = Product.LifecycleState.PUBLISHED,
        ).token
    }

    private fun existsActiveOnPublishedProductByBrandToken(brandToken: Token<BRAND>): Boolean {
        return transactor.callPrimaryReadOnly { session ->
            CustomizationFieldsAnnouncementBannerQueries.existsActiveOnPublishedProductByBrandToken(
                session = session,
                brandToken = brandToken,
            )
        }
    }

    private fun notificationContent(brandToken: Token<BRAND>): BrandHomepageBanner? {
        return actionScoper.withBrandToken(brandToken) { banner.getNotificationContent() }
    }
}
