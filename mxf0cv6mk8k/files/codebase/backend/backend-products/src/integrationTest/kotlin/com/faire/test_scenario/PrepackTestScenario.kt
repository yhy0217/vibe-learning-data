package com.faire.test_scenario

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.images.uploadImage
import com.faire.infra.FaireCdns.FAIRE_IMAGE_CDN_URL
import com.faire.product.PrePackProductBuilder
import com.faire.product.buildReplicated
import com.faire.product.buildUsaPrice
import com.faire.proto.data.Brand
import com.faire.proto.data.Image
import com.faire.proto.data.Image.Type.HERO
import com.faire.proto.data.Product
import com.faire.proto.data.ProductCollection
import com.faire.scenario.TestScenario
import com.faire.scenario.TestScenarioFactory
import com.faire.test.BrandBuilder
import com.faire.users.BrandUserTester
import com.faire.users.RetailerUserTester
import com.google.inject.Provider
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Test scenario for prepack-related tests.
 */
@TagProductArea(ProductArea.PREPACKS)
internal class PrepackTestScenario(
    val brand: Brand,
    val brandUser: BrandUserTester,
    val retailerUser: RetailerUserTester,
    val prepackProduct: Product,
    val prepackCollection: ProductCollection,
    val product2: Product,
    val collection2: ProductCollection,
) : TestScenario {
    /**
     * Factory class for PrepackTestScenario.
     */
    @Singleton
    class Factory @Inject internal constructor(
        private val brandUserTesterFactory: BrandUserTester.Factory,
        private val brandBuilderProvider: Provider<BrandBuilder>,
        private val retailerUserTesterFactory: RetailerUserTester.Factory,
        private val prePackProductBuilderProvider: Provider<PrePackProductBuilder>,
        private val serviceEventFixture: ServiceEventFixture,
    ) : TestScenarioFactory<PrepackTestScenario>() {
        override fun create(): PrepackTestScenario {
            val brand = brandBuilderProvider.get()
                .setFirstOrderMinimumAmountCents(200_00L)
                .setAcceptInsiderPartnershipTerms(false)
                .build()
            val brandUser = brandUserTesterFactory.signUp(brand.token!!)
            brandUser.uploadImage()
            val (product, collection) = createDefaultPrepack(brand.token!!.toToken(), "Tasseled Cardigan Pack A")
            val (product2, collection2) = createDefaultPrepack(brand.token!!.toToken(), "Tasseled cardigan Pack A")

            val retailerUser = retailerUserTesterFactory.signUp()

            return PrepackTestScenario(
                brand = brand,
                brandUser = brandUser,
                retailerUser = retailerUser,
                prepackProduct = product,
                prepackCollection = collection,
                product2 = product2,
                collection2 = collection2,
            )
        }

        private fun createDefaultPrepack(brandToken: Token<BRAND>, prepackName: String): Pair<Product, ProductCollection> {
            return prePackProductBuilderProvider.get()
                .withProduct {
                    setName("Test Product")
                    setPrices(
                        listOf(buildUsaPrice(wholesalePriceMinor = 40_00L, retailPriceMinor = 80_00L)),
                    )
                    setImages(
                        listOf(Image(width = 9, height = 9, url = "${FAIRE_IMAGE_CDN_URL}/prepack-image.jpg", type = HERO)),
                    )
                }
                .setPackName(prepackName)
                .setSizeVariations(mapOf("S" to 1, "M" to 2, "L" to 2, "XL" to 1))
                .buildReplicated(brandToken, serviceEventFixture)
        }
    }
}
