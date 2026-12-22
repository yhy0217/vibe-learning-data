package com.faire.catalogs.replication

import com.faire.brand.createShopPreferences
import com.faire.brand.getShopPreferences
import com.faire.brand.updateShopPreferences
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.brand.shop_preferences.service.DefaultProductImageTagFetcher
import com.faire.catalogs.images.UpdateProductImageTagsJob
import com.faire.catalogs.persistence.queries.ShopPreferencesQueries
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.event.ServiceEventFixture
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOP_SETTINGS)
internal class ShopPreferencesEventConsumerTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var defaultProductImageTagFetcher: DefaultProductImageTagFetcher

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Test
    fun `upserting shop preferences works correctly`() {
        val brandToken = Token.generate<BRAND>()

        assertThat(defaultProductImageTagFetcher.getDefaultProductImageTag(brandToken)).isNull()

        serviceEventFixture.createShopPreferences(
            brandToken = brandToken,
            productImageTags = null,
        )

        assertThat(defaultProductImageTagFetcher.getDefaultProductImageTag(brandToken)).isNull()

        serviceEventFixture.updateShopPreferences(
            brandToken = brandToken,
            productImageTags = "CROP_IT",
        )

        assertThat(defaultProductImageTagFetcher.getDefaultProductImageTag(brandToken)).isEqualTo("CROP_IT")
    }

    @Test
    fun `use custom product sort is replicated on insert`() {
        val brandTokenWithCustomSort = Token.generate<BRAND>()
        val brandTokenWithoutCustomSort = Token.generate<BRAND>()

        serviceEventFixture.createShopPreferences(
            brandToken = brandTokenWithCustomSort,
            useCustomProductSort = true,
        )
        serviceEventFixture.createShopPreferences(
            brandToken = brandTokenWithoutCustomSort,
            useCustomProductSort = false,
        )

        assertThat(getUseCustomProductSort(brandTokenWithCustomSort)).isTrue()
        assertThat(getUseCustomProductSort(brandTokenWithoutCustomSort)).isFalse()
    }

    @Test
    fun `changing only use custom product sort updates it without publishing an image tags job`() {
        val brandToken = Token.generate<BRAND>()
        serviceEventFixture.createShopPreferences(
            brandToken = brandToken,
            productImageTags = "CROP_IT",
            useCustomProductSort = false,
        )
        assertThat(jobPublisher.takePublishedJobs<UpdateProductImageTagsJob>()).hasSize(1)

        serviceEventFixture.updateShopPreferences(
            brandToken = brandToken,
            productImageTags = "CROP_IT",
            useCustomProductSort = true,
        )

        assertThat(getUseCustomProductSort(brandToken)).isTrue()
        assertThat(jobPublisher.publishedJobs<UpdateProductImageTagsJob>()).isEmpty()
    }

    @Test
    fun `a re-published event at the same version fills a null use custom product sort`() {
        val brandToken = Token.generate<BRAND>()
        val event = serviceEventFixture.createShopPreferences(brandToken = brandToken, useCustomProductSort = true)

        transactor.callPrimary { session ->
            session.doWork { conn ->
                conn.prepareStatement(
                    "UPDATE shop_preferences SET use_custom_product_sort = NULL WHERE brand_token = ?",
                )
                    .use { statement ->
                        statement.setString(1, brandToken.id)
                        statement.executeUpdate()
                    }
            }
        }

        assertThat(getUseCustomProductSort(brandToken)).isNull()

        val republishedEvent = serviceEventFixture.getShopPreferences(brandToken)
        assertThat(republishedEvent.version).isEqualTo(event.version)
        eventBus.simulatePublish(republishedEvent)

        assertThat(getUseCustomProductSort(brandToken)).isTrue()
    }

    private fun getUseCustomProductSort(brandToken: Token<BRAND>): Boolean? {
        return transactor.callPrimaryReadOnly { session ->
            ShopPreferencesQueries.getShopPreferencesOrNull(session, brandToken)!!.useCustomProductSort
        }
    }
}
