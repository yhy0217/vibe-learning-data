package com.faire.layout.actions.seo

import com.faire.api.NotFoundException
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.users.AnonymousUserTester
import com.faire.layout.users.BrandUserTester
import com.faire.settings.SettingsMutator
import com.faire.taxonomy.CategoryC4State
import com.faire.taxonomy.setCategoryC4State
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.SEO)
internal class SeoCategoryMetadataActionTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    lateinit var anonymousUserTesterFactory: AnonymousUserTester.Factory

    @Inject
    lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    lateinit var testSetupHelper: TestSetupHelper

    @Inject
    lateinit var settingsMutator: SettingsMutator

    lateinit var anonymousUserTester: AnonymousUserTester

    @BeforeEach
    fun setUp() {
        anonymousUserTester = anonymousUserTesterFactory.create()
    }

    @Test
    fun `returns populated response with default title and canonical url`() {
        val response = anonymousUserTester.getCategoryMetaData("Jewelry|Rings")

        assertThat(response.title).isNotBlank()
        assertThat(response.description).isNotBlank()
        assertThat(response.alternate?.canonical).endsWith("/category/Jewelry/subcategory/Rings")
    }

    @Test
    fun `appends brandValue path to canonical url`() {
        val response = anonymousUserTester.getCategoryMetaData("Jewelry|Rings", brandValue = "women-owned")

        assertThat(response.title).isNotBlank()
        assertThat(response.alternate?.canonical).contains("/category/Jewelry/subcategory/Rings")
        assertThat(response.alternate?.canonical).contains("women-owned")
    }

    @Test
    fun `accepts productType query parameter without crashing`() {
        val response = anonymousUserTester.getCategoryMetaData(
            "Jewelry|Rings",
            brandValue = null,
            productType = "diamond-rings",
        )

        assertThat(response.title).isNotBlank()
        assertThat(response.alternate?.canonical).contains("/category/Jewelry/subcategory/Rings")
    }

    @Test
    fun `C4 deep category request throws not found when deep category nodes are disabled`() {
        settingsMutator.setCategoryC4State(CategoryC4State.FULLY_DISABLED)

        assertThatThrownBy {
            anonymousUserTester.getCategoryMetaData("Jewelry|Rings|Bangle|Gold Bangle")
        }.isInstanceOf(NotFoundException::class.java)
    }

    @Test
    fun `C4 deep category request throws not found for a path not in the tree`() {
        settingsMutator.setCategoryC4State(CategoryC4State.ENABLED_FOR_LOGGED_OUT)

        assertThatThrownBy {
            anonymousUserTester.getCategoryMetaData("Jewelry|Rings|Bangle|Not A Real C4")
        }.isInstanceOf(NotFoundException::class.java)
    }

    @Test
    fun `C5 attribute name request throws not found for logged-in users`() {
        val brand = testSetupHelper.createBrand()
        val brandUser = brandUserTesterFactory.create(brand.token)

        assertThatThrownBy {
            brandUser.getCategoryMetaData(
                "Jewelry|Rings|Bangle",
                brandValue = null,
                productType = "bangle-bracelet",
                attributeName = "gold-bangle-bracelet",
            )
        }.isInstanceOf(NotFoundException::class.java)
    }

    @Test
    fun `C5 attribute name request throws not found for an invalid attribute`() {
        assertThatThrownBy {
            anonymousUserTester.getCategoryMetaData(
                "Jewelry|Rings|Bangle",
                brandValue = null,
                productType = "bangle-bracelet",
                attributeName = "not-a-real-c5-attribute",
            )
        }.isInstanceOf(NotFoundException::class.java)
    }
}
