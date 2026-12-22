package com.faire.layout_compiler.product_tiles

import com.faire.catalogs.videos.ProductVideoEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_VIDEO
import com.faire.common.toToken
import com.faire.core.event.TestEventBus
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.ProductForEnrichment
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.users.RetailerUserTester
import com.faire.layout_compiler.ComponentDisplayPage
import com.faire.proto.data.MediaAssetOverride
import com.faire.proto.data.MediaAssetOverride.MediaAssetFormat.AUTOPLAY_VIDEO
import com.faire.proto.data.Product
import com.faire.proto.data.PromotedTypeList
import com.faire.proto.data.Video
import com.faire.proto.products.PromotedType
import com.faire.scope.LegacyRenderingConfig
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import com.faire.proto.data.RpcProduct as RpcProductProto

private const val VIDEO_URL = "https://cdn.faire.com/v_tile.m3u8"
private const val MISSING_VIDEO_MESSAGE = "No playable video for products marked as video tiles"

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCT_TILE)
internal class LayoutRpcLeanProductTileAdapterTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var layoutRpcLeanProductTileAdapter: LayoutRpcLeanProductTileAdapter

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var eventBus: TestEventBus

    @Test
    fun `layoutLeanProductTileAdapter fetches tiles and logs impressions correctly`() {
        val brand = testSetupHelper.createBrand()

        val retailerUser = retailerUserTesterFactory.create()
        val product1 = testSetupHelper.createProductForBrand(
            brand.token,
            name = "Sky Blue Jeans",
            perStyleMinOrderQuantity = 3L,
            unitMultiplier = 1L,
        )

        val product2 = testSetupHelper.createProductForBrand(
            brand.token,
            name = "Sky Blue Jeans 2",
            perStyleMinOrderQuantity = 3L,
            unitMultiplier = 1L,
        )

        val products = listOf(
            RpcProductProto(
                token = product1.token.id,
                isPromoted = true,
                promotedTypeList = PromotedTypeList(promotedTypes = listOf(PromotedType.ADS)),
                productCandidateId = "abc",
            ),
            RpcProductProto(
                token = product2.token.id,
                isPromoted = false,
                promotedTypeList = PromotedTypeList(promotedTypes = listOf()),
                productCandidateId = "xyz",
            ),
        )

        val leanProductTiles = retailerUser.inSession {
            layoutRpcLeanProductTileAdapter.toLeanProductTiles(
                products = products.map { ProductForEnrichment.fromProto(it) },
                renderingConfig = LegacyRenderingConfig.DISCOVER,
                displayPage = ComponentDisplayPage.DISPLAY_PAGE_UNKNOWN,
            )
        }.products[LegacyRenderingConfig.DISCOVER].orEmpty()

        assertThat(leanProductTiles).hasSize(2)

        with(leanProductTiles[0].product!!) {
            assertThat(isPromoted!!).isTrue()
            assertThat(promotedBy).containsExactly(PromotedType.ADS)
            assertThat(impressionId).isEqualTo("abc")
            assertThat(token).isEqualTo(product1.token.id)
            assertThat(name).isEqualTo("Sky Blue Jeans")
            assertThat(preorderable).isFalse()
            assertThat(makerBestSeller).isFalse()
            assertThat(isNew).isTrue()
            assertThat(perStyleMinOrderQuantity).isEqualTo(3L)
            assertThat(state).isEqualTo(Product.State.FOR_SALE)
        }

        with(leanProductTiles[1].product!!) {
            assertThat(isPromoted!!).isFalse()
            assertThat(promotedBy).isEmpty()
            assertThat(impressionId).isEqualTo("xyz")
            assertThat(token).isEqualTo(product2.token.id)
            assertThat(name).isEqualTo("Sky Blue Jeans 2")
            assertThat(preorderable).isFalse()
            assertThat(makerBestSeller).isFalse()
            assertThat(isNew).isTrue()
            assertThat(perStyleMinOrderQuantity).isEqualTo(3L)
            assertThat(state).isEqualTo(Product.State.FOR_SALE)
        }
    }

    @Test
    fun `toLeanProductTilesFromTokens generates a real impressionId instead of leaving it null`() {
        val brand = testSetupHelper.createBrand()
        val retailerUser = retailerUserTesterFactory.create()
        val product = testSetupHelper.createProductForBrand(brand.token)

        // These tokens never came from a search/ranking candidate, so there is no search-issued
        // impressionId to carry forward; the adapter must generate one rather than leaving it null.
        val leanProductTiles = retailerUser.inSession {
            layoutRpcLeanProductTileAdapter.toLeanProductTilesFromTokens(
                productTokens = listOf(product.token),
                renderingConfig = LegacyRenderingConfig.DISCOVER,
                displayPage = ComponentDisplayPage.DISPLAY_PAGE_UNKNOWN,
            )
        }.products[LegacyRenderingConfig.DISCOVER].orEmpty()

        assertThat(leanProductTiles).hasSize(1)
        assertThat(leanProductTiles.single().product!!.impressionId).isNotBlank()
    }

    @Test
    fun `marking a product as an autoplay video tile attaches its video with the static image as the poster`() {
        val brand = testSetupHelper.createBrand()
        val retailerUser = retailerUserTesterFactory.create()
        val videoProduct = testSetupHelper.createProductForBrand(brand.token)
        val staticProduct = testSetupHelper.createProductForBrand(brand.token)
        publishProductVideo(videoProduct.token, brand.token)

        val leanProductTiles = retailerUser.inSession {
            layoutRpcLeanProductTileAdapter.toLeanProductTiles(
                products = listOf(
                    ProductForEnrichment.fromProto(
                        RpcProductProto(
                            token = videoProduct.token.id,
                            isPromoted = true,
                            mediaAssetOverride = MediaAssetOverride(format = AUTOPLAY_VIDEO),
                        ),
                    ),
                    ProductForEnrichment.fromProto(
                        RpcProductProto(token = staticProduct.token.id, isPromoted = true),
                    ),
                ),
                renderingConfig = LegacyRenderingConfig.DISCOVER,
                displayPage = ComponentDisplayPage.DISPLAY_PAGE_UNKNOWN,
            )
        }.products[LegacyRenderingConfig.DISCOVER].orEmpty()

        with(leanProductTiles[0]) {
            assertThat(bestVideo!!.url).isEqualTo(VIDEO_URL)
            assertThat(bestVideo!!.thumbnail).isNotNull().isEqualTo(bestImage)
        }
        assertThat(leanProductTiles[1].bestVideo).isNull()
    }

    @Test
    fun `marking a product with no replicated video leaves it a static tile`() {
        val brand = testSetupHelper.createBrand()
        val retailerUser = retailerUserTesterFactory.create()
        val product = testSetupHelper.createProductForBrand(brand.token)

        val leanProductTiles = retailerUser.inSession {
            layoutRpcLeanProductTileAdapter.toLeanProductTiles(
                products = listOf(
                    ProductForEnrichment.fromProto(
                        RpcProductProto(
                            token = product.token.id,
                            isPromoted = true,
                            mediaAssetOverride = MediaAssetOverride(format = AUTOPLAY_VIDEO),
                        ),
                    ),
                ),
                renderingConfig = LegacyRenderingConfig.DISCOVER,
                displayPage = ComponentDisplayPage.DISPLAY_PAGE_UNKNOWN,
            )
        }.products[LegacyRenderingConfig.DISCOVER].orEmpty()

        with(leanProductTiles.single()) {
            assertThat(bestVideo).isNull()
            assertThat(bestImage).isNotNull()
        }
        with(TestErrorAppender.takeLastEntriesContaining { it.message.contains(MISSING_VIDEO_MESSAGE) }.single()) {
            assertThat(metadata).containsEntry(
                CustomLogDetails.key("missingTileVideoProductTokens"),
                listOf(product.token.id),
            )
        }
    }

    private fun publishProductVideo(productToken: Token<PRODUCT>, brandToken: Token<BRAND>) {
        eventBus.simulatePublish(
            ProductVideoEvent(
                token = "pv_${productToken.id}".toToken<PRODUCT_VIDEO>(),
                version = 1L,
                videoId = 1L,
                productToken = productToken,
                brandToken = brandToken,
                state = "PUBLISHED",
                isDeleted = false,
                video = Video(token = "v_tile", url = VIDEO_URL, state = Video.State.PROCESSED),
            ),
        )
    }
}
