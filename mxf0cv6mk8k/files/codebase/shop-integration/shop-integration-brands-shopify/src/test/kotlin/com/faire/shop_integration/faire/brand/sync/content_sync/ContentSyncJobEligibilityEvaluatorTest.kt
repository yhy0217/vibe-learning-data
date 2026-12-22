package com.faire.shop_integration.faire.brand.sync.content_sync

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER_POS_BRAND_LINK
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shop_integration.faire.brand.sync.content_sync.BrandProductContentSyncService.ContentSyncSettings
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_SHOPIFY_CONTENT_SYNC)
internal class ContentSyncJobEligibilityEvaluatorTest {
    private val brandLinkToken: Token<RETAILER_POS_BRAND_LINK> = Token.generate()

    @Test
    fun `hasEnabledSyncTypeFor returns true when pushImagesOnly and image sync is enabled`() {
        val result = ContentSyncJobEligibilityEvaluator.hasEnabledSyncTypeFor(
            job = buildJob(pushImagesOnly = true),
            settings = ContentSyncSettings.FULLY_DISABLED.copy(pushImages = true),
        )

        assertThat(result).isTrue()
    }

    @Test
    fun `hasEnabledSyncTypeFor returns false when pushImagesOnly even if text fields are enabled`() {
        val result = ContentSyncJobEligibilityEvaluator.hasEnabledSyncTypeFor(
            job = buildJob(pushImagesOnly = true),
            settings = ContentSyncSettings.FULLY_DISABLED.copy(pushNames = true),
        )

        assertThat(result).isFalse()
    }

    @Test
    fun `hasEnabledSyncTypeFor returns false when every sync type is disabled`() {
        val result = ContentSyncJobEligibilityEvaluator.hasEnabledSyncTypeFor(
            job = buildJob(),
            settings = ContentSyncSettings.FULLY_DISABLED,
        )

        assertThat(result).isFalse()
    }

    @Test
    fun `hasEnabledSyncTypeFor returns true when the scoped image field is enabled`() {
        val result = ContentSyncJobEligibilityEvaluator.hasEnabledSyncTypeFor(
            job = buildJob(),
            settings = ContentSyncSettings.FULLY_DISABLED.copy(pushImages = true),
        )

        assertThat(result).isTrue()
    }

    @Test
    fun `hasEnabledSyncTypeFor returns true when the scoped text field is enabled`() {
        val result = ContentSyncJobEligibilityEvaluator.hasEnabledSyncTypeFor(
            job = buildJob(),
            settings = ContentSyncSettings.FULLY_DISABLED.copy(pushNames = true),
        )

        assertThat(result).isTrue()
    }

    @Test
    fun `hasEnabledScopedImageField returns true for unscoped job when images are enabled`() {
        val result = ContentSyncJobEligibilityEvaluator.hasEnabledScopedImageField(
            job = buildJob(fields = null),
            settings = ContentSyncSettings.FULLY_DISABLED.copy(pushImages = true),
        )

        assertThat(result).isTrue()
    }

    @Test
    fun `hasEnabledScopedImageField returns false for unscoped job when images are disabled`() {
        val result = ContentSyncJobEligibilityEvaluator.hasEnabledScopedImageField(
            job = buildJob(fields = null),
            settings = ContentSyncSettings.FULLY_DISABLED,
        )

        assertThat(result).isFalse()
    }

    @Test
    fun `hasEnabledScopedImageField returns false when the field scope excludes images even if enabled`() {
        val result = ContentSyncJobEligibilityEvaluator.hasEnabledScopedImageField(
            job = buildJob(fields = setOf(ContentSyncField.NAME)),
            settings = ContentSyncSettings.FULLY_DISABLED.copy(pushImages = true),
        )

        assertThat(result).isFalse()
    }

    @Test
    fun `hasEnabledScopedImageField returns true when the field scope includes images and they are enabled`() {
        val result = ContentSyncJobEligibilityEvaluator.hasEnabledScopedImageField(
            job = buildJob(fields = setOf(ContentSyncField.IMAGES)),
            settings = ContentSyncSettings.FULLY_DISABLED.copy(pushImages = true),
        )

        assertThat(result).isTrue()
    }

    @Test
    fun `hasEnabledScopedTextField returns true for unscoped job when any text field is enabled`() {
        val result = ContentSyncJobEligibilityEvaluator.hasEnabledScopedTextField(
            job = buildJob(fields = null),
            settings = ContentSyncSettings.FULLY_DISABLED.copy(pushDescriptions = true),
        )

        assertThat(result).isTrue()
    }

    @Test
    fun `hasEnabledScopedTextField returns false for unscoped job when no text field is enabled`() {
        val result = ContentSyncJobEligibilityEvaluator.hasEnabledScopedTextField(
            job = buildJob(fields = null),
            settings = ContentSyncSettings.FULLY_DISABLED,
        )

        assertThat(result).isFalse()
    }

    @Test
    fun `hasEnabledScopedTextField returns true when the field scope includes an enabled text field`() {
        val result = ContentSyncJobEligibilityEvaluator.hasEnabledScopedTextField(
            job = buildJob(fields = setOf(ContentSyncField.SKU)),
            settings = ContentSyncSettings.FULLY_DISABLED.copy(pushSku = true),
        )

        assertThat(result).isTrue()
    }

    @Test
    fun `hasEnabledScopedTextField returns false when the field scope excludes every enabled text field`() {
        val result = ContentSyncJobEligibilityEvaluator.hasEnabledScopedTextField(
            job = buildJob(fields = setOf(ContentSyncField.DESCRIPTION)),
            settings = ContentSyncSettings.FULLY_DISABLED.copy(pushSku = true),
        )

        assertThat(result).isFalse()
    }

    @Test
    fun `hasEnabledScopedTextField ignores images in the field scope`() {
        val result = ContentSyncJobEligibilityEvaluator.hasEnabledScopedTextField(
            job = buildJob(fields = setOf(ContentSyncField.IMAGES)),
            settings = ContentSyncSettings.FULLY_DISABLED.copy(pushImages = true, pushNames = true),
        )

        assertThat(result).isFalse()
    }

    private fun buildJob(
        pushImagesOnly: Boolean? = false,
        fields: Set<ContentSyncField>? = null,
    ): FaireProductPushAllContentJob {
        return FaireProductPushAllContentJob(
            brandLinkToken = brandLinkToken,
            pushImagesOnly = pushImagesOnly,
            fields = fields,
        )
    }
}
