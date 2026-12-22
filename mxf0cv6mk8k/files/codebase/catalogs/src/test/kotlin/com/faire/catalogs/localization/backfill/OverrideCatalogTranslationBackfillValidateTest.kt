package com.faire.catalogs.localization.backfill

import com.faire.backfila.client.BaseBackfillConfig
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.jobqueue.NoopJobPublisher
import org.assertj.core.api.Assertions.assertThatCode
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.TRANSLATIONS)
internal class OverrideCatalogTranslationBackfillValidateTest {
    private val jobPublisher = NoopJobPublisher()

    @Test
    fun `validate accepts real production table name`() {
        val backfill = OverrideCatalogTranslationBackfill(jobPublisher)
        val config = BaseBackfillConfig(
            parameters = OverrideCatalogTranslationBackfill.Parameters(
                tableName = "products",
                columnName = "name",
                entityId = "123456",
                locale = "de_DE",
                translationText = "Test",
            ),
            parametersMap = mapOf(),
        )

        assertThatCode { backfill.validate(config) }.doesNotThrowAnyException()
    }

    @Test
    fun `validate rejects invalid table name`() {
        val backfill = OverrideCatalogTranslationBackfill(jobPublisher)
        val config = BaseBackfillConfig(
            parameters = OverrideCatalogTranslationBackfill.Parameters(
                tableName = "nonexistent_table",
                columnName = "name",
                entityId = "123456",
                locale = "de_DE",
                translationText = "Test",
            ),
            parametersMap = mapOf(),
        )

        assertThatThrownBy { backfill.validate(config) }
            .isInstanceOf(IllegalArgumentException::class.java)
            .hasMessageContaining("Invalid table name 'nonexistent_table'")
    }

    @Test
    fun `validate rejects unsupported locale string`() {
        val backfill = OverrideCatalogTranslationBackfill(jobPublisher)
        val config = BaseBackfillConfig(
            parameters = OverrideCatalogTranslationBackfill.Parameters(
                tableName = "test_localizable_entities",
                columnName = "first_string",
                entityId = "1",
                locale = "invalid_locale",
                translationText = "x",
            ),
            parametersMap = mapOf(),
        )

        assertThatThrownBy { backfill.validate(config) }
            .isInstanceOf(IllegalArgumentException::class.java)
            .hasMessageContaining("Invalid locale")
    }
}
