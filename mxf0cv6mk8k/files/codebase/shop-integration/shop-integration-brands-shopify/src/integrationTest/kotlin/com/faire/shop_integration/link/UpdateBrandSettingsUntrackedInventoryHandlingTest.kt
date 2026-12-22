package com.faire.shop_integration.link

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Transactor
import com.faire.persistence.load
import com.faire.shop_integration.RetailerPosBrandLinkSettings.UntrackedInventoryHandling
import com.faire.shop_integration.RetailerPosUpdateBrandSettingsRequest
import com.faire.shop_integration.faire.brand.sync.inventory.FaireBrandInventoryPusherJob
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.exceptions.BadRequestException
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import com.faire.shop_integration.link.brand.UntrackedInventoryHandling as DbUntrackedInventoryHandling

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_PREFERENCES)
internal class UpdateBrandSettingsUntrackedInventoryHandlingTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    private lateinit var brandsPosTester: BrandsPosTester

    @BeforeEach
    fun setup() {
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder
            .get()
            .buildBrandTester()
    }

    @Test
    fun `update untrackedInventoryHandling to IGNORE persists and is reflected in next read`() {
        val settings = brandsPosTester.getBrandSettings()
        assertThat(settings.untrackedInventoryHandling).isNull()

        val newSettings = settings.copy(
            untrackedInventoryHandling = UntrackedInventoryHandling.IGNORE,
        )
        brandsPosTester.updateBrandSettings(
            RetailerPosUpdateBrandSettingsRequest(settings = newSettings),
        )

        val updatedSettings = brandsPosTester.getBrandSettings()
        assertThat(updatedSettings.untrackedInventoryHandling).isEqualTo(UntrackedInventoryHandling.IGNORE)

        transactor.callPrimaryReadOnly { session ->
            val dbBrandLink = session.load(brandsPosTester.getBrandLinkId())
            assertThat(dbBrandLink.untrackedInventoryHandling).isEqualTo(DbUntrackedInventoryHandling.IGNORE)
        }
    }

    @Test
    fun `update untrackedInventoryHandling to MIRROR_POS persists and is reflected in next read`() {
        transactor.callPrimary { session ->
            val dbBrandLink = session.load(brandsPosTester.getBrandLinkId())
            dbBrandLink.untrackedInventoryHandling = DbUntrackedInventoryHandling.IGNORE
        }

        val settings = brandsPosTester.getBrandSettings()
        assertThat(settings.untrackedInventoryHandling).isEqualTo(UntrackedInventoryHandling.IGNORE)

        val newSettings = settings.copy(
            untrackedInventoryHandling = UntrackedInventoryHandling.MIRROR_POS,
        )
        brandsPosTester.updateBrandSettings(
            RetailerPosUpdateBrandSettingsRequest(settings = newSettings),
        )

        val updatedSettings = brandsPosTester.getBrandSettings()
        assertThat(updatedSettings.untrackedInventoryHandling).isEqualTo(UntrackedInventoryHandling.MIRROR_POS)

        transactor.callPrimaryReadOnly { session ->
            val dbBrandLink = session.load(brandsPosTester.getBrandLinkId())
            assertThat(dbBrandLink.untrackedInventoryHandling).isEqualTo(DbUntrackedInventoryHandling.MIRROR_POS)
        }
    }

    @Test
    fun `update request with unknown untrackedInventoryHandling throws BadRequestException`() {
        assertThatThrownBy {
            brandsPosTester.updateBrandSettings(
                RetailerPosUpdateBrandSettingsRequest(
                    settings = brandsPosTester.getBrandSettings().copy(
                        untrackedInventoryHandling = UntrackedInventoryHandling.UNTRACKED_INVENTORY_HANDLING_UNKNOWN,
                    ),
                ),
            )
        }.isInstanceOf(BadRequestException::class.java)
            .hasMessage("untrackedInventoryHandling cannot be UNTRACKED_INVENTORY_HANDLING_UNKNOWN")
    }

    @Test
    fun `getBrandSettings returns null when untrackedInventoryHandling is unset on entity`() {
        transactor.callPrimary { session ->
            val dbBrandLink = session.load(brandsPosTester.getBrandLinkId())
            dbBrandLink.untrackedInventoryHandling = null
        }

        assertThat(brandsPosTester.getBrandSettings().untrackedInventoryHandling).isNull()
    }

    @Test
    fun `update untrackedInventoryHandling to MIRROR_POS from null publishes inventory resync when sync enabled`() {
        transactor.callPrimary { session ->
            val dbBrandLink = session.load(brandsPosTester.getBrandLinkId())
            dbBrandLink.untrackedInventoryHandling = null
        }

        brandsPosTester.toggleInventorySyncSetting(true)
        jobPublisher.takePublishedJobs<FaireBrandInventoryPusherJob>()

        val settings = brandsPosTester.getBrandSettings()
        brandsPosTester.updateBrandSettings(
            RetailerPosUpdateBrandSettingsRequest(
                settings = settings.copy(
                    untrackedInventoryHandling = UntrackedInventoryHandling.MIRROR_POS,
                ),
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            val dbBrandLink = session.load(brandsPosTester.getBrandLinkId())
            assertThat(dbBrandLink.untrackedInventoryHandling).isEqualTo(DbUntrackedInventoryHandling.MIRROR_POS)
        }

        val inventoryJobs = jobPublisher.takePublishedJobs<FaireBrandInventoryPusherJob>()
        assertThat(inventoryJobs).hasSize(1)
        assertThat(inventoryJobs.first().syncAll).isTrue()
    }

    @Test
    fun `update request that omits untrackedInventoryHandling leaves stored preference unchanged`() {
        transactor.callPrimary { session ->
            val dbBrandLink = session.load(brandsPosTester.getBrandLinkId())
            dbBrandLink.untrackedInventoryHandling = DbUntrackedInventoryHandling.IGNORE
        }

        val settingsBefore = brandsPosTester.getBrandSettings()
        assertThat(settingsBefore.untrackedInventoryHandling).isEqualTo(UntrackedInventoryHandling.IGNORE)

        brandsPosTester.updateBrandSettings(
            RetailerPosUpdateBrandSettingsRequest(
                settings = brandsPosTester.getBrandSettings().copy(
                    push_orders = true,
                ),
            ),
        )

        val settingsAfter = brandsPosTester.getBrandSettings()
        assertThat(settingsAfter.untrackedInventoryHandling).isEqualTo(UntrackedInventoryHandling.IGNORE)

        transactor.callPrimaryReadOnly { session ->
            val dbBrandLink = session.load(brandsPosTester.getBrandLinkId())
            assertThat(dbBrandLink.untrackedInventoryHandling).isEqualTo(DbUntrackedInventoryHandling.IGNORE)
        }
    }

    @Test
    fun `changing untrackedInventoryHandling to MIRROR_POS with inventory sync enabled publishes inventory job`() {
        transactor.callPrimary { session ->
            val dbBrandLink = session.load(brandsPosTester.getBrandLinkId())
            dbBrandLink.untrackedInventoryHandling = DbUntrackedInventoryHandling.IGNORE
        }

        brandsPosTester.toggleInventorySyncSetting(true)
        jobPublisher.takePublishedJobs<FaireBrandInventoryPusherJob>()

        val settings = brandsPosTester.getBrandSettings()
        brandsPosTester.updateBrandSettings(
            RetailerPosUpdateBrandSettingsRequest(
                settings = settings.copy(
                    untrackedInventoryHandling = UntrackedInventoryHandling.MIRROR_POS,
                ),
            ),
        )

        val inventoryJobs = jobPublisher.takePublishedJobs<FaireBrandInventoryPusherJob>()
        assertThat(inventoryJobs).hasSize(1)
        assertThat(inventoryJobs.first().syncAll).isTrue()
    }

    @Test
    fun `changing untrackedInventoryHandling to IGNORE with inventory sync enabled does not publish inventory job`() {
        brandsPosTester.toggleInventorySyncSetting(true)
        jobPublisher.takePublishedJobs<FaireBrandInventoryPusherJob>()

        val settings = brandsPosTester.getBrandSettings()
        brandsPosTester.updateBrandSettings(
            RetailerPosUpdateBrandSettingsRequest(
                settings = settings.copy(
                    untrackedInventoryHandling = UntrackedInventoryHandling.IGNORE,
                ),
            ),
        )

        assertThat(jobPublisher.takePublishedJobs<FaireBrandInventoryPusherJob>()).isEmpty()
    }

    @Test
    fun `changing untrackedInventoryHandling with inventory sync disabled does not publish inventory job`() {
        brandsPosTester.toggleInventorySyncSetting(false)
        jobPublisher.takePublishedJobs<FaireBrandInventoryPusherJob>()

        val settings = brandsPosTester.getBrandSettings()
        brandsPosTester.updateBrandSettings(
            RetailerPosUpdateBrandSettingsRequest(
                settings = settings.copy(
                    untrackedInventoryHandling = UntrackedInventoryHandling.MIRROR_POS,
                ),
            ),
        )

        assertThat(jobPublisher.takePublishedJobs<FaireBrandInventoryPusherJob>()).isEmpty()
    }

    @Test
    fun `updating untrackedInventoryHandling to the same value does not publish inventory job`() {
        transactor.callPrimary { session ->
            val dbBrandLink = session.load(brandsPosTester.getBrandLinkId())
            dbBrandLink.untrackedInventoryHandling = DbUntrackedInventoryHandling.MIRROR_POS
        }

        brandsPosTester.toggleInventorySyncSetting(true)
        jobPublisher.takePublishedJobs<FaireBrandInventoryPusherJob>()

        val settings = brandsPosTester.getBrandSettings()
        assertThat(settings.untrackedInventoryHandling).isEqualTo(UntrackedInventoryHandling.MIRROR_POS)

        brandsPosTester.updateBrandSettings(
            RetailerPosUpdateBrandSettingsRequest(
                settings = settings.copy(
                    untrackedInventoryHandling = UntrackedInventoryHandling.MIRROR_POS,
                ),
            ),
        )

        assertThat(jobPublisher.takePublishedJobs<FaireBrandInventoryPusherJob>()).isEmpty()
    }
}
