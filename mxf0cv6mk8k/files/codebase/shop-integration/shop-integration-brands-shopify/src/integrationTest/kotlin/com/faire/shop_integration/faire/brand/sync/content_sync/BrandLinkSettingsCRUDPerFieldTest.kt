package com.faire.shop_integration.faire.brand.sync.content_sync

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.shop_integration.RetailerPosBrandLinkSettings.ContentSyncFieldSettings
import com.faire.shop_integration.RetailerPosUpdateBrandSettingsRequest
import com.faire.shop_integration.link.brand.BrandLinkQueries
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_CONTENT_SYNC)
internal class BrandLinkSettingsCRUDPerFieldTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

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
    fun `per-field enable publishes scoped backfill job for newly enabled fields only`() {
        updatePerFieldContentSync(
            ContentSyncFieldSettings(
                pushSku = true,
            ),
        )

        assertThat(jobPublisher.takePublishedJobs<FaireProductPushScopedContentJob>().single().fields)
            .isEqualTo(setOf(ContentSyncField.SKU))
    }

    @Test
    fun `per-field enable does not publish backfill when only disabling fields`() {
        updatePerFieldContentSync(
            ContentSyncFieldSettings(
                pushNames = true,
                pushSku = true,
            ),
        )
        jobPublisher.takePublishedJobs<FaireProductPushScopedContentJob>()

        updatePerFieldContentSync(
            ContentSyncFieldSettings(
                pushNames = false,
            ),
        )

        assertThat(jobPublisher.takePublishedJobs<FaireProductPushScopedContentJob>()).isEmpty()
    }

    @Test
    fun `per-field enable flips only the requested fields and sets their enabled-at`() {
        updatePerFieldContentSync(
            ContentSyncFieldSettings(
                pushNames = true,
                pushSku = true,
            ),
        )

        readDbBrandLink { _, dbBrandLink ->
            assertThat(dbBrandLink.pushNames).isTrue()
            assertThat(dbBrandLink.pushSku).isTrue()
            assertThat(dbBrandLink.pushNamesEnabledAt).isEqualTo(clock.currentInstant())
            assertThat(dbBrandLink.pushSkuEnabledAt).isEqualTo(clock.currentInstant())

            assertThat(dbBrandLink.pushDescriptions).isFalse()
            assertThat(dbBrandLink.pushImages).isFalse()
            assertThat(dbBrandLink.pushUpc).isFalse()
            assertThat(dbBrandLink.pushHarmonizedSystemCode).isFalse()
            assertThat(dbBrandLink.pushWeight).isFalse()
            assertThat(dbBrandLink.pushCountryOfOrigin).isFalse()

            assertThat(dbBrandLink.pushDescriptionsEnabledAt).isNull()
            assertThat(dbBrandLink.pushImagesEnabledAt).isNull()
            assertThat(dbBrandLink.pushUpcEnabledAt).isNull()
            assertThat(dbBrandLink.pushHarmonizedSystemCodeEnabledAt).isNull()
            assertThat(dbBrandLink.pushWeightEnabledAt).isNull()
            assertThat(dbBrandLink.pushCountryOfOriginEnabledAt).isNull()
        }
    }

    @Test
    fun `per-field disable clears only the requested field and its enabled-at`() {
        updatePerFieldContentSync(
            ContentSyncFieldSettings(
                pushNames = true,
                pushSku = true,
            ),
        )

        updatePerFieldContentSync(
            ContentSyncFieldSettings(
                pushNames = false,
            ),
        )

        readDbBrandLink { _, dbBrandLink ->
            assertThat(dbBrandLink.pushNames).isFalse()
            assertThat(dbBrandLink.pushNamesEnabledAt).isNull()

            assertThat(dbBrandLink.pushSku).isTrue()
            assertThat(dbBrandLink.pushSkuEnabledAt).isEqualTo(clock.currentInstant())
        }
    }

    @Test
    fun `echoed unchanged field settings honor the master toggle`() {
        val currentSettings = brandsPosTester.getBrandSettings()
        assertThat(currentSettings.contentSync).isFalse()

        brandsPosTester.updateBrandSettings(
            RetailerPosUpdateBrandSettingsRequest(
                settings = currentSettings.copy(contentSync = true),
            ),
        )

        readDbBrandLink { _, dbBrandLink ->
            assertThat(dbBrandLink.contentSyncEnabled).isTrue()
            assertThat(dbBrandLink.fullContentSyncEnabled).isFalse()
        }
    }

    @Test
    fun `master off still applies field settings in the same request, but sync stays gated`() {
        brandsPosTester.updateBrandSettings(
            RetailerPosUpdateBrandSettingsRequest(
                settings = brandsPosTester.getBrandSettings().copy(
                    contentSync = false,
                    contentSyncFieldSettings = ContentSyncFieldSettings(pushNames = true),
                ),
            ),
        )

        readDbBrandLink { _, dbBrandLink ->
            assertThat(dbBrandLink.pushNames).isTrue()
            assertThat(dbBrandLink.contentSyncEnabled).isFalse()
        }

        assertThat(jobPublisher.takePublishedJobs<FaireProductPushScopedContentJob>()).isEmpty()
        assertThat(jobPublisher.takePublishedJobs<FaireProductPushAllContentJob>()).isEmpty()
    }

    @Test
    fun `echoed partial settings preserve the partial selection on master-on`() {
        updatePerFieldContentSync(
            ContentSyncFieldSettings(
                pushNames = true,
            ),
        )

        val partialSettings = brandsPosTester.getBrandSettings()
        assertThat(partialSettings.contentSync).isTrue()

        brandsPosTester.updateBrandSettings(
            RetailerPosUpdateBrandSettingsRequest(
                settings = partialSettings.copy(contentSync = true),
            ),
        )

        readDbBrandLink { _, dbBrandLink ->
            assertThat(dbBrandLink.fullContentSyncEnabled).isFalse()
            assertThat(dbBrandLink.pushNames).isTrue()
            assertThat(dbBrandLink.pushDescriptions).isFalse()
        }
    }

    @Test
    fun `master off preserves per-field flags but gates sync`() {
        updatePerFieldContentSync(
            ContentSyncFieldSettings(
                pushNames = true,
                pushDescriptions = true,
                pushImages = true,
                pushSku = true,
                pushUpc = true,
                pushHarmonizedSystemCode = true,
                pushWeight = true,
                pushCountryOfOrigin = true,
            ),
        )

        brandsPosTester.updateBrandSettings(
            RetailerPosUpdateBrandSettingsRequest(
                settings = brandsPosTester.getBrandSettings().copy(contentSync = false),
            ),
        )

        readDbBrandLink { _, dbBrandLink ->
            assertThat(dbBrandLink.contentSyncEnabled).isFalse()

            assertThat(dbBrandLink.pushNames).isTrue()
            assertThat(dbBrandLink.pushDescriptions).isTrue()
            assertThat(dbBrandLink.pushImages).isTrue()
            assertThat(dbBrandLink.pushSku).isTrue()
            assertThat(dbBrandLink.pushUpc).isTrue()
            assertThat(dbBrandLink.pushHarmonizedSystemCode).isTrue()
            assertThat(dbBrandLink.pushWeight).isTrue()
            assertThat(dbBrandLink.pushCountryOfOrigin).isTrue()

            assertThat(dbBrandLink.isImageContentSyncEnabled()).isFalse()
            assertThat(dbBrandLink.isTextContentSyncEnabled()).isFalse()
        }
    }

    @Test
    fun `master off then on restores the previous selection instead of enabling every field`() {
        updatePerFieldContentSync(
            ContentSyncFieldSettings(
                pushNames = true,
                pushSku = true,
            ),
        )
        jobPublisher.takePublishedJobs<FaireProductPushScopedContentJob>()

        // Flip only the master bit, echoing the field settings back untouched, so this asserts the
        // selection is restored by the master flip itself rather than re-specified by the request.
        brandsPosTester.updateBrandSettings { it.copy(contentSync = false) }
        assertThat(jobPublisher.takePublishedJobs<FaireProductPushScopedContentJob>()).isEmpty()

        brandsPosTester.updateBrandSettings { it.copy(contentSync = true) }

        readDbBrandLink { _, dbBrandLink ->
            assertThat(dbBrandLink.contentSyncEnabled).isTrue()
            assertThat(dbBrandLink.fullContentSyncEnabled).isFalse()

            assertThat(dbBrandLink.pushNames).isTrue()
            assertThat(dbBrandLink.pushSku).isTrue()
            assertThat(dbBrandLink.pushDescriptions).isFalse()
            assertThat(dbBrandLink.pushImages).isFalse()
            assertThat(dbBrandLink.pushUpc).isFalse()
            assertThat(dbBrandLink.pushHarmonizedSystemCode).isFalse()
            assertThat(dbBrandLink.pushWeight).isFalse()
            assertThat(dbBrandLink.pushCountryOfOrigin).isFalse()
        }

        // Re-enabling backfills only the fields the brand had selected, never all of them.
        assertThat(jobPublisher.takePublishedJobs<FaireProductPushAllContentJob>()).isEmpty()
        assertThat(jobPublisher.takePublishedJobs<FaireProductPushScopedContentJob>().single().fields)
            .isEqualTo(setOf(ContentSyncField.NAME, ContentSyncField.SKU))
    }

    @Test
    fun `master on with all fields explicitly off publishes no backfill`() {
        brandsPosTester.updateBrandSettings(
            RetailerPosUpdateBrandSettingsRequest(
                settings = brandsPosTester.getBrandSettings().copy(
                    contentSync = true,
                    contentSyncFieldSettings = ContentSyncFieldSettings(
                        pushNames = false,
                        pushDescriptions = false,
                        pushImages = false,
                        pushSku = false,
                        pushUpc = false,
                        pushHarmonizedSystemCode = false,
                        pushWeight = false,
                        pushCountryOfOrigin = false,
                    ),
                ),
            ),
        )

        readDbBrandLink { _, dbBrandLink ->
            assertThat(dbBrandLink.contentSyncEnabled).isTrue()
            assertThat(dbBrandLink.fullContentSyncEnabled).isFalse()
        }

        assertThat(jobPublisher.takePublishedJobs<FaireProductPushScopedContentJob>()).isEmpty()
    }

    @Test
    fun `disabling a field does not spuriously flip master off`() {
        updatePerFieldContentSync(
            ContentSyncFieldSettings(
                pushNames = true,
                pushSku = true,
            ),
        )

        updatePerFieldContentSync(
            ContentSyncFieldSettings(
                pushNames = false,
                pushSku = true,
            ),
        )

        readDbBrandLink { _, dbBrandLink ->
            assertThat(dbBrandLink.contentSyncEnabled).isTrue()
            assertThat(dbBrandLink.pushNames).isFalse()
            assertThat(dbBrandLink.pushSku).isTrue()
        }
    }

    private fun updatePerFieldContentSync(fieldSettings: ContentSyncFieldSettings) {
        brandsPosTester.updateBrandSettings { settings ->
            settings.copy(
                contentSync = true,
                contentSyncFieldSettings = fieldSettings,
            )
        }
    }

    private fun readDbBrandLink(block: (ReadSession, DbBrandLink) -> Unit) {
        transactor.callPrimaryReadOnly { session ->
            val dbBrandLink = BrandLinkQueries.findActiveByBrandToken(session, brandsPosTester.brandToken)!!
            block(session, dbBrandLink)
        }
    }
}
