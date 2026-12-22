package com.faire.client.fake

import com.faire.address.Country
import com.faire.catalogs.client.fake.FakeCatalogsRPCServiceUpdateProductBlockingServer
import com.faire.catalogs.products.ProductCustomizationEvent
import com.faire.catalogs.products.ProductEvent
import com.faire.catalogs.products.createProduct
import com.faire.catalogs.products.createProductCustomization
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
import com.faire.products.inventory.InventoryQuantity
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.Product
import com.faire.proto.data.ProductCustomization
import com.faire.proto.data.ProductCustomizationTypeEnum.CustomizationType
import com.faire.proto.product.BrandProductUpdate
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val CUSTOMIZATION_CHARGE_CENTS = 5_00L
private const val MONOGRAM_FIELD_NAME = "Monogram"
private const val ACTIVE_FIELD_NAME = "Active field"
private const val INACTIVE_FIELD_NAME = "Inactive field"
private const val NEW_FIELD_NAME = "New field"

@MiskTest(startService = false)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class FakeCatalogsRPCServiceUpdateProductCustomizationsBlockingServerTest {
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
    fun `updating customization with empty additionalCharges clears non-deleted charges`() {
        val existingProduct = createDraftProductWithVariationMap()
        val existingCustomization = createTextCustomization(
            product = existingProduct,
            fieldName = MONOGRAM_FIELD_NAME,
            active = true,
            orderIndex = 0,
            additionalChargeAmount = listOf(
                ProductCustomizationEvent.AdditionalChargeAmount(
                    country = Country.USA,
                    countryGroup = null,
                    chargeAmount = FaireMoney(amountCents = CUSTOMIZATION_CHARGE_CENTS, currency = "USD"),
                    deleted = false,
                ),
            ),
        )

        catalogsRPCServiceUpdateProductBlockingServer.UpdateProduct(
            UpdateProductRequest(
                product = BrandProductUpdate(
                    token = existingProduct.token.id,
                    brandToken = existingProduct.brandToken.id,
                    customizations = listOf(
                        ProductCustomization(
                            token = existingCustomization.token.id,
                            type = CustomizationType.TEXT,
                            active = true,
                            additionalCharges = listOf(),
                        ),
                    ),
                    updateMask = FieldMaskBuilder<BrandProductUpdate>()
                        .add(BrandProductUpdate::customizations)
                        .build(),
                ),
            ),
        )

        val storedCustomization = serviceEventFixture.getProductCustomizationsByProduct(existingProduct.token).single()
        assertThat(storedCustomization.additionalChargeAmount).singleElement().satisfies {
            assertThat(it.deleted).isTrue()
        }
    }

    @Test
    fun `updating customizations reorders active requested fields before inactive omitted fields`() {
        val existingProduct = createDraftProductWithVariationMap()
        val activeCustomization = createTextCustomization(
            product = existingProduct,
            fieldName = ACTIVE_FIELD_NAME,
            active = true,
            orderIndex = 0,
        )
        createTextCustomization(
            product = existingProduct,
            fieldName = INACTIVE_FIELD_NAME,
            active = false,
            orderIndex = 1,
        )

        catalogsRPCServiceUpdateProductBlockingServer.UpdateProduct(
            UpdateProductRequest(
                product = BrandProductUpdate(
                    token = existingProduct.token.id,
                    brandToken = existingProduct.brandToken.id,
                    customizations = listOf(
                        ProductCustomization(
                            token = activeCustomization.token.id,
                            type = CustomizationType.TEXT,
                            active = true,
                            fieldName = ACTIVE_FIELD_NAME,
                        ),
                        ProductCustomization(
                            type = CustomizationType.TEXT,
                            active = true,
                            fieldName = NEW_FIELD_NAME,
                        ),
                    ),
                    updateMask = FieldMaskBuilder<BrandProductUpdate>()
                        .add(BrandProductUpdate::customizations)
                        .build(),
                ),
            ),
        )

        val storedCustomizations = serviceEventFixture.getProductCustomizationsByProduct(existingProduct.token)
        with(storedCustomizations) {
            assertThat(associate { it.fieldName to it.orderIndex }).containsExactlyInAnyOrderEntriesOf(
                mapOf(
                    ACTIVE_FIELD_NAME to 0,
                    NEW_FIELD_NAME to 1,
                    INACTIVE_FIELD_NAME to 2,
                ),
            )
            assertThat(map { it.orderIndex }).doesNotHaveDuplicates()
        }
    }

    private fun createDraftProductWithVariationMap(): ProductEvent {
        val brandToken = Token.generate<BRAND>()
        val product = serviceEventFixture.createProduct(
            brandToken = brandToken,
            name = "Customizable Product",
            lifecycleState = Product.LifecycleState.DRAFT,
        )
        serviceEventFixture.createProductVariationMap(
            productToken = product.token,
            brandToken = brandToken,
        )
        return product
    }

    private fun createTextCustomization(
        product: ProductEvent,
        fieldName: String,
        active: Boolean,
        orderIndex: Int,
        additionalChargeAmount: List<ProductCustomizationEvent.AdditionalChargeAmount> = listOf(),
    ): ProductCustomizationEvent {
        return serviceEventFixture.createProductCustomization(
            productToken = product.token,
            brandToken = product.brandToken,
            type = CustomizationType.TEXT,
            required = false,
            minOrderQuantity = InventoryQuantity.Quantity.Zero,
            instructions = "",
            retailerInputMaxChars = 255L,
            active = active,
            localizedData = listOf(),
            additionalChargeAmount = additionalChargeAmount,
            fieldName = fieldName,
            orderIndex = orderIndex,
        )
    }
}
