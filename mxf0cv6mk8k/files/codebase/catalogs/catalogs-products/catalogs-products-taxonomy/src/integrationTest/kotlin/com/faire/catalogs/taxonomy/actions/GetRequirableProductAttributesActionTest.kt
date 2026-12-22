package com.faire.catalogs.taxonomy.actions

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.settings.RetailerProductRequirementsSettings.REQUIRABLE_TAXONOMY_ATTRIBUTE_SLUGS
import com.faire.catalogs.taxonomy.endpoint.GetRequirableProductAttributesAction
import com.faire.catalogs.test.users.RetailerUserTester
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.products.taxonomy.createTaxonomyAttribute
import com.faire.products.taxonomy.createTaxonomyAttributeValue
import com.faire.products.taxonomy.updateTaxonomyAttribute
import com.faire.products.taxonomy.updateTaxonomyAttributeValue
import com.faire.settings.SettingsMutator
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.UPMARKET_PLUS)
internal class GetRequirableProductAttributesActionTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Test
    fun `returns allowlisted active attributes with their values and display names`() {
        val colorAttribute = serviceEventFixture.createTaxonomyAttribute("Color")
        val redValue = serviceEventFixture.createTaxonomyAttributeValue("Red", colorAttribute.token)
        val blueValue = serviceEventFixture.createTaxonomyAttributeValue("Blue", colorAttribute.token)
        val materialAttribute = serviceEventFixture.createTaxonomyAttribute("Material")
        settingsMutator.writeSingleValue(
            REQUIRABLE_TAXONOMY_ATTRIBUTE_SLUGS,
            setOf(colorAttribute.slug, materialAttribute.slug),
        )

        val retailerUser = retailerUserTesterFactory.signUp()
        val response = retailerUser.action<GetRequirableProductAttributesAction>()
            .getRequirableProductAttributes()

        val colorProto = response.attributes.single { it.attribute?.token == colorAttribute.token.id }
        assertThat(colorProto.attribute?.name).isEqualTo("Color")
        assertThat(colorProto.values.map { it.token })
            .containsExactlyInAnyOrder(redValue.token.id, blueValue.token.id)
        assertThat(colorProto.values.map { it.value_ }).containsExactlyInAnyOrder("Red", "Blue")

        val materialProto = response.attributes.single { it.attribute?.token == materialAttribute.token.id }
        assertThat(materialProto.attribute?.name).isEqualTo("Material")
        assertThat(materialProto.values).isEmpty()
    }

    @Test
    fun `excludes attributes that are not on the allowlist`() {
        val allowedAttribute = serviceEventFixture.createTaxonomyAttribute("Diet")
        val offListAttribute = serviceEventFixture.createTaxonomyAttribute("Thread Count")
        settingsMutator.writeSingleValue(REQUIRABLE_TAXONOMY_ATTRIBUTE_SLUGS, setOf(allowedAttribute.slug))

        val retailerUser = retailerUserTesterFactory.signUp()
        val response = retailerUser.action<GetRequirableProductAttributesAction>()
            .getRequirableProductAttributes()

        assertThat(response.attributes.map { it.attribute?.token })
            .contains(allowedAttribute.token.id)
            .doesNotContain(offListAttribute.token.id)
    }

    @Test
    fun `returns nothing when the allowlist is empty`() {
        serviceEventFixture.createTaxonomyAttribute("Care Instructions")

        val retailerUser = retailerUserTesterFactory.signUp()
        val response = retailerUser.action<GetRequirableProductAttributesAction>()
            .getRequirableProductAttributes()

        assertThat(response.attributes).isEmpty()
    }

    @Test
    fun `excludes deleted attributes and deleted values`() {
        val scentAttribute = serviceEventFixture.createTaxonomyAttribute("Scent")
        val fruityValue = serviceEventFixture.createTaxonomyAttributeValue("Fruity", scentAttribute.token)
        val muskyValue = serviceEventFixture.createTaxonomyAttributeValue("Musky", scentAttribute.token)
        serviceEventFixture.updateTaxonomyAttributeValue(muskyValue.token) { it.copy(deleted = true) }

        val retiredAttribute = serviceEventFixture.createTaxonomyAttribute("Retired")
        serviceEventFixture.updateTaxonomyAttribute(retiredAttribute.token) { it.copy(deleted = true) }
        settingsMutator.writeSingleValue(
            REQUIRABLE_TAXONOMY_ATTRIBUTE_SLUGS,
            setOf(scentAttribute.slug, retiredAttribute.slug),
        )

        val retailerUser = retailerUserTesterFactory.signUp()
        val response = retailerUser.action<GetRequirableProductAttributesAction>()
            .getRequirableProductAttributes()

        assertThat(response.attributes.map { it.attribute?.token }).doesNotContain(retiredAttribute.token.id)

        val scentProto = response.attributes.single { it.attribute?.token == scentAttribute.token.id }
        assertThat(scentProto.values.map { it.token }).containsExactly(fruityValue.token.id)
    }
}
