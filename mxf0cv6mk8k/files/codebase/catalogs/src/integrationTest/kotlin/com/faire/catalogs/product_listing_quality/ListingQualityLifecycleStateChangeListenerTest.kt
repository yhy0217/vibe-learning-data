package com.faire.catalogs.product_listing_quality

import com.faire.brand.createBrand
import com.faire.brands.BrandEvent
import com.faire.catalogs.CatalogsCRUDApiHelper
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.product_listing_quality.real_time_recommendation.DescriptionRecommendationJob
import com.faire.catalogs.product_listing_quality.real_time_recommendation.images.AutoCropRecommendationJob
import com.faire.catalogs.updateProduct
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.fieldmask.FieldMaskBuilder
import com.faire.core.protos.toBrandProductUpdate
import com.faire.jobqueue.TestJobPublisher
import com.faire.product.ProductBuilder
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState
import com.faire.settings.CoreProductListingQualitySettings.ENABLE_PRODUCT_BULK_UPLOAD_IMAGE_AUTO_CROP
import com.faire.settings.SettingsMutator
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
@MiskTest(startService = true)
internal class ListingQualityLifecycleStateChangeListenerTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var catalogsCRUDApiHelper: CatalogsCRUDApiHelper

    private lateinit var brand: BrandEvent

    @BeforeEach
    fun `setup data`() {
        brand = serviceEventFixture.createBrand()
        jobPublisher.clearJobs<AutoCropRecommendationJob>()
        jobPublisher.clearJobs<DescriptionRecommendationJob>()
    }

    @Test
    fun `on product first published, auto crop job is published`() {
        // When - creating a published product
        productBuilderProvider.get()
            .setLifecycleState(LifecycleState.PUBLISHED)
            .build(brand)

        // Then - auto crop job is published
        val autoCropJobs = jobPublisher.publishedJobs<AutoCropRecommendationJob>()
        assertThat(autoCropJobs).hasSize(1)
    }

    @Test
    fun `on product first published, auto crop job is not published when setting is disabled`() {
        // Given - auto crop generation is disabled
        settingsMutator.writeSingleValue(
            setting = ENABLE_PRODUCT_BULK_UPLOAD_IMAGE_AUTO_CROP,
            value = false,
        )

        // When - creating a published product
        productBuilderProvider.get()
            .setLifecycleState(LifecycleState.PUBLISHED)
            .build(brand)

        // Then - no auto crop job is published
        val autoCropJobs = jobPublisher.publishedJobs<AutoCropRecommendationJob>()
        assertThat(autoCropJobs).isEmpty()
    }

    @Test
    fun `on product published, description job is published`() {
        productBuilderProvider.get()
            .setLifecycleState(LifecycleState.PUBLISHED)
            .build(brand)

        val descriptionJobs = jobPublisher.publishedJobs<DescriptionRecommendationJob>()
        assertThat(descriptionJobs).hasSize(1)
    }

    @Test
    fun `on product published without taxonomy type, description job is not published`() {
        // When - creating a published product without taxonomy type
        productBuilderProvider.get()
            .setLifecycleState(LifecycleState.PUBLISHED)
            .publishWithoutDefaultTaxonomyType()
            .build(brand)

        // Then - no description job is published
        val descriptionJobs = jobPublisher.publishedJobs<DescriptionRecommendationJob>()
        assertThat(descriptionJobs).isEmpty()
    }

    @Test
    fun `on product re-published after unpublish, description job is published`() {
        val publishedProduct = productBuilderProvider.get()
            .setLifecycleState(LifecycleState.PUBLISHED)
            .build(brand)
            .toBrandProductUpdate()

        // And - clear jobs from first publish
        jobPublisher.clearJobs<DescriptionRecommendationJob>()

        // When - unpublish, then publish again
        catalogsCRUDApiHelper.updateProduct(
            publishedProduct.copy(
                updateMask = FieldMaskBuilder<Product>()
                    .add(Product::lifecycleState)
                    .build(),
                lifecycleState = LifecycleState.DRAFT,
            ),
        )
        catalogsCRUDApiHelper.updateProduct(
            publishedProduct.copy(
                updateMask = FieldMaskBuilder<Product>()
                    .add(Product::lifecycleState)
                    .build(),
                lifecycleState = LifecycleState.PUBLISHED,
            ),
        )

        // Then - description job is published on re-publish
        val descriptionJobs = jobPublisher.publishedJobs<DescriptionRecommendationJob>()
        assertThat(descriptionJobs).hasSize(1)
    }
}
