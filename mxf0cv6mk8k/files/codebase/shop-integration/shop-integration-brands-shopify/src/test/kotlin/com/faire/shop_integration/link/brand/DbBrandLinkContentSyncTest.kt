package com.faire.shop_integration.link.brand

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shop_integration.faire.brand.sync.content_sync.BrandProductContentSyncService
import com.faire.shop_integration.faire.brand.sync.content_sync.isImageContentSyncEnabled
import com.faire.shop_integration.faire.brand.sync.content_sync.isTextContentSyncEnabled
import com.faire.shop_integration.faire.brand.sync.content_sync.toContentSyncSettings
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.Instant

@TagProductArea(ProductArea.BRAND_SHOPIFY_CONTENT_SYNC)
internal class DbBrandLinkContentSyncTest {
    private val NOW: Instant = Instant.parse("2026-07-17T00:00:00Z")
    private val LATER: Instant = Instant.parse("2026-07-18T00:00:00Z")

    private fun DbBrandLink.enableAllContentSyncFields(now: Instant) {
        enablePushNames(now)
        enablePushDescriptions(now)
        enablePushImages(now)
        enablePushSku(now)
        enablePushUpc(now)
        enablePushHarmonizedSystemCode(now)
        enablePushWeight(now)
        enablePushCountryOfOrigin(now)
    }

    @Test
    fun `enableContentSyncMaster sets the bit and stamps the timestamp`() {
        val dbBrandLink = DbBrandLink().apply { enableContentSyncMaster(NOW) }

        assertThat(dbBrandLink.contentSyncMasterEnabled).isTrue()
        assertThat(dbBrandLink.contentSyncMasterEnabledAt).isEqualTo(NOW)
    }

    @Test
    fun `enableContentSyncMaster keeps the original timestamp when already enabled`() {
        val dbBrandLink = DbBrandLink().apply {
            enableContentSyncMaster(NOW)
            enableContentSyncMaster(LATER)
        }

        assertThat(dbBrandLink.contentSyncMasterEnabledAt).isEqualTo(NOW)
    }

    @Test
    fun `disableContentSyncMaster clears the bit and the timestamp`() {
        val dbBrandLink = DbBrandLink().apply {
            enableContentSyncMaster(NOW)
            disableContentSyncMaster()
        }

        assertThat(dbBrandLink.contentSyncMasterEnabled).isFalse()
        assertThat(dbBrandLink.contentSyncMasterEnabledAt).isNull()
    }

    @Test
    fun `enableContentSync turns on every field and the master bit`() {
        val dbBrandLink = DbBrandLink().apply { enableContentSync(NOW) }

        assertThat(dbBrandLink.contentSyncEnabled).isTrue()
        assertThat(dbBrandLink.fullContentSyncEnabled).isTrue()
        assertThat(dbBrandLink.contentSyncMasterEnabled).isTrue()
        assertThat(dbBrandLink.contentSyncMasterEnabledAt).isEqualTo(NOW)
    }

    @Test
    fun `disableContentSync clears every field and the master bit`() {
        val dbBrandLink = DbBrandLink().apply {
            enableContentSync(NOW)
            disableContentSync()
        }

        assertThat(dbBrandLink.contentSyncEnabled).isFalse()
        assertThat(dbBrandLink.contentSyncMasterEnabled).isFalse()
        assertThat(dbBrandLink.contentSyncMasterEnabledAt).isNull()
    }

    @Test
    fun `contentSyncEnabled reflects the master bit not the fields`() {
        val dbBrandLink = DbBrandLink().apply { enablePushSku(NOW) }

        assertThat(dbBrandLink.pushSku).isTrue()
        assertThat(dbBrandLink.contentSyncEnabled).isFalse()
    }

    @Test
    fun `master off gates sync while preserving the per-field flags`() {
        val dbBrandLink = DbBrandLink().apply {
            enableAllContentSyncFields(NOW)
            disableContentSyncMaster()
        }

        assertThat(dbBrandLink.pushNames).isTrue()
        assertThat(dbBrandLink.pushImages).isTrue()
        assertThat(dbBrandLink.contentSyncEnabled).isFalse()
        assertThat(dbBrandLink.toContentSyncSettings())
            .isEqualTo(BrandProductContentSyncService.ContentSyncSettings.FULLY_DISABLED)
        assertThat(dbBrandLink.isImageContentSyncEnabled()).isFalse()
        assertThat(dbBrandLink.isTextContentSyncEnabled()).isFalse()
    }

    @Test
    fun `master on with all fields off is enabled but syncs nothing`() {
        val dbBrandLink = DbBrandLink().apply { enableContentSyncMaster(NOW) }

        assertThat(dbBrandLink.contentSyncEnabled).isTrue()
        assertThat(dbBrandLink.fullContentSyncEnabled).isFalse()
        assertThat(dbBrandLink.toContentSyncSettings())
            .isEqualTo(BrandProductContentSyncService.ContentSyncSettings.FULLY_DISABLED)
        assertThat(dbBrandLink.isImageContentSyncEnabled()).isFalse()
        assertThat(dbBrandLink.isTextContentSyncEnabled()).isFalse()
    }

    @Test
    fun `master on with a partial selection syncs only the selected fields`() {
        val dbBrandLink = DbBrandLink().apply {
            enablePushNames(NOW)
            enableContentSyncMaster(NOW)
        }

        assertThat(dbBrandLink.contentSyncEnabled).isTrue()
        assertThat(dbBrandLink.toContentSyncSettings())
            .isNotEqualTo(BrandProductContentSyncService.ContentSyncSettings.FULLY_DISABLED)
        assertThat(dbBrandLink.isTextContentSyncEnabled()).isTrue()
        assertThat(dbBrandLink.isImageContentSyncEnabled()).isFalse()
    }

    @Test
    fun `master off then on restores the prior selection`() {
        val dbBrandLink = DbBrandLink().apply {
            enablePushNames(NOW)
            enablePushSku(NOW)
            disableContentSyncMaster()
            enableContentSyncMaster(LATER)
        }

        assertThat(dbBrandLink.contentSyncEnabled).isTrue()
        assertThat(dbBrandLink.contentSyncMasterEnabledAt).isEqualTo(LATER)
        assertThat(dbBrandLink.pushNames).isTrue()
        assertThat(dbBrandLink.pushSku).isTrue()
        assertThat(dbBrandLink.pushDescriptions).isFalse()
        assertThat(dbBrandLink.isTextContentSyncEnabled()).isTrue()
    }
}
