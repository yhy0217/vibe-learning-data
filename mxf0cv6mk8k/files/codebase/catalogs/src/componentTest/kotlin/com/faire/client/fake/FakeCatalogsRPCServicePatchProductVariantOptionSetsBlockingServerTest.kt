package com.faire.client.fake

import com.faire.catalogs.client.fake.FakeCatalogsRPCServicePatchProductVariantOptionSetsBlockingServer
import com.faire.catalogs.products.ProductVariationMapEvent
import com.faire.catalogs.products.createProduct
import com.faire.catalogs.products.createProductVariationMap
import com.faire.catalogs.proto.PatchProductVariantOptionSetsRequest
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.event.ServiceEventFixture
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.localization.proto.LocaleKey
import com.faire.proto.currency.CurrencyUnit
import com.faire.proto.data.ProductVariationMap
import com.faire.proto.languages.Language
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = false)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class FakeCatalogsRPCServicePatchProductVariantOptionSetsBlockingServerTest {

    @MiskTestModule
    val module = object : KAbstractModule() {
        override fun configure() {
            install(FakeCatalogsRPCServiceBlockingServerTestModule)
        }
    }

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var catalogsRPCServicePatchProductVariantOptionSetsBlockingServer:
        FakeCatalogsRPCServicePatchProductVariantOptionSetsBlockingServer

    @Inject
    private lateinit var eventBus: TestEventBus

    @Test
    fun `patch updates variation map and emits event`() {
        val brandToken: Token<BRAND> = Token.generate()
        val productEvent = serviceEventFixture.createProduct(brandToken = brandToken)
        serviceEventFixture.createProductVariationMap(productEvent.token, brandToken)
        eventBus.clearEvents<ProductVariationMapEvent>()

        val patchRequest = PatchProductVariantOptionSetsRequest(
            productToken = productEvent.token.id,
            brandToken = brandToken.id,
            brandCatalogCurrency = CurrencyUnit.USD,
            productVariationMap = ProductVariationMap(
                entries = listOf(
                    ProductVariationMap.Entry(name = "color", values = listOf("blue", "yellow", "red")),
                    ProductVariationMap.Entry(name = "size", values = listOf("small", "medium", "large")),
                ),
            ),
            localeKey = LocaleKey(language = Language.ENG),
        )

        catalogsRPCServicePatchProductVariantOptionSetsBlockingServer.PatchProductVariantOptionSets(patchRequest)

        val published = eventBus.takeEvents<ProductVariationMapEvent>().single()
        with(published) {
            assertThat(productToken).isEqualTo(productEvent.token)
            assertThat(brandToken).isEqualTo(brandToken)
            assertThat(entries.map { it.name }).containsExactlyInAnyOrder("color", "size")
            assertThat(entries.single { it.name == "color" }.values.map { it.value }).containsExactly(
                "blue",
                "yellow",
                "red",
            )
        }
    }
}
