package com.faire.layout.persistence

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.localization.LocaleKey
import com.faire.taxonomy.metrics.TaxonomyLegacyLocalizedDataReadMetric
import com.faire.taxonomy.metrics.TaxonomyLegacyLocalizedDataReadMetric.Labels
import com.faire.taxonomy.metrics.TaxonomyLegacyLocalizedDataReadMetric.Root
import com.faire.taxonomy.metrics.TaxonomyLegacyLocalizedDataReadMetric.Site
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

@ExtendWith(TestMetricsExtension::class)
@TagProductArea(ProductArea.TAXONOMY)
internal class DbTaxonomyLegacyLocalizedDataReadMetricTest {
    @Test
    fun `taxonomy type lookups count under the type root`() {
        val dbTaxonomyType = DbTaxonomyType()

        assertThat(dbTaxonomyType.getDataForLocale(LocaleKey.FRENCH)).isNull()
        dbTaxonomyType.getDataForLocale(LocaleKey.ENGLISH)

        assertEntityCount(Root.TAXONOMY_TYPE, 2)
        assertNotCounted(Root.TAXONOMY_ATTRIBUTE)
    }

    @Test
    fun `taxonomy attribute lookups count under the attribute root`() {
        assertThat(DbTaxonomyAttribute().getDataForLocale(LocaleKey.FRENCH)).isNull()

        assertEntityCount(Root.TAXONOMY_ATTRIBUTE, 1)
        assertNotCounted(Root.TAXONOMY_TYPE)
    }

    @Test
    fun `taxonomy attribute value lookups count under the attribute root`() {
        assertThat(DbTaxonomyAttributeValue().getDataForLocale(LocaleKey.GERMAN)).isNull()

        assertEntityCount(Root.TAXONOMY_ATTRIBUTE, 1)
        assertNotCounted(Root.TAXONOMY_TYPE)
    }

    private fun assertEntityCount(root: Root, count: Int) {
        assertThatMetric(TaxonomyLegacyLocalizedDataReadMetric)
            .withLabels(Labels.SITE withValue Site.ENTITY_LOCALIZED_DATA, Labels.ROOT withValue root)
            .hasCountOf(count)
    }

    private fun assertNotCounted(root: Root) {
        assertThatMetric(TaxonomyLegacyLocalizedDataReadMetric)
            .withLabels(Labels.SITE withValue Site.ENTITY_LOCALIZED_DATA, Labels.ROOT withValue root)
            .recordedNoMetrics()
    }
}
