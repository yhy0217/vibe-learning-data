package com.faire.client.fake

import com.faire.catalogs.client.fake.FakeCatalogsRPCServiceUpdateProductBlockingServer
import com.faire.catalogs.products.createProduct
import com.faire.catalogs.products.createProductVariationMap
import com.faire.catalogs.products.getProductCustomizationsByProduct
import com.faire.catalogs.proto.UpdateProductRequest
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.protos.fieldmask.FieldMaskBuilder
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.Product
import com.faire.proto.data.ProductCustomizationAdditionalCharge
import com.faire.proto.data.ProductCustomizationTypeEnum.CustomizationType
import com.faire.proto.data.ProductCustomizationV2
import com.faire.proto.data.ProductCustomizationsV2
import com.faire.proto.geo.GeoConstraint
import com.faire.proto.iso3166.ISO3166Alpha3
import com.faire.proto.product.BrandProductUpdate
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val CUSTOMIZATION_CHARGE_CENTS = 5_00L

@MiskTest(startService = false)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class FakeCatalogsRPCServiceUpdateProductCustomizationsV2BlockingServerTest {
    @MiskTestModule
    val module = object : KAbstractModule() {
        override fun configure() {
            install(FakeCatalogsRPCServiceBlockingServerTestModule)
        }
    }

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var catalogsRPCServiceUpdateProductBlockingServer: FakeCatalogsRPCServiceUpdateProductBlockingServer

    @Test
    fun `a customizationsV2 write stores the charge on the first active field and zero on the rest`() {
        val brandToken = Token.generate<BRAND>()
        val existingProduct = serviceEventFixture.createProduct(
            brandToken = brandToken,
            name = "Customizable Product",
            lifecycleState = Product.LifecycleState.DRAFT,
        )
        serviceEventFixture.createProductVariationMap(
            productToken = existingProduct.token,
            brandToken = brandToken,
        )
        val charge = FaireMoney(amountCents = CUSTOMIZATION_CHARGE_CENTS, currency = "USD")

        catalogsRPCServiceUpdateProductBlockingServer.UpdateProduct(
            UpdateProductRequest(
                product = BrandProductUpdate(
                    token = existingProduct.token.id,
                    brandToken = brandToken.id,
                    customizationsV2 = ProductCustomizationsV2(
                        additionalCharges = listOf(
                            ProductCustomizationAdditionalCharge(
                                geoConstraint = GeoConstraint(country = ISO3166Alpha3.USA),
                                additionalCharge = charge,
                            ),
                        ),
                        customizations = listOf(
                            ProductCustomizationV2(type = CustomizationType.TEXT, active = true, fieldName = "Monogram"),
                            ProductCustomizationV2(type = CustomizationType.LIST, active = true, fieldName = "Thread color"),
                            ProductCustomizationV2(type = CustomizationType.IMAGE, active = true, fieldName = "Logo"),
                        ),
                    ),
                    updateMask = FieldMaskBuilder<BrandProductUpdate>()
                        .add(BrandProductUpdate::customizations)
                        .build(),
                ),
            ),
        )

        val storedCustomizations = serviceEventFixture.getProductCustomizationsByProduct(existingProduct.token)
        assertThat(storedCustomizations).hasSize(3).allSatisfy { assertThat(it.active).isTrue() }
        val storedChargesByType = storedCustomizations
            .associate { it.type to it.additionalChargeAmount.single().chargeAmount }
        assertThat(storedChargesByType).containsExactlyInAnyOrderEntriesOf(
            mapOf(
                CustomizationType.TEXT to charge,
                CustomizationType.LIST to charge.copy(amountCents = 0L),
                CustomizationType.IMAGE to charge.copy(amountCents = 0L),
            ),
        )
    }
}
