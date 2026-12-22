package com.faire.layout

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.translator.LayoutElementTranslator
import com.faire.layout.users.RetailerUserTester
import com.faire.layout_compiler.layout_calculator.LayoutCalculatorContext
import com.faire.proto.data.LayoutElement
import jakarta.inject.Inject
import misk.scope.ActionScoped
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Disabled
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
internal class LayoutElementTranslatorTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var layoutElementTranslator: LayoutElementTranslator

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var actionScopedLayoutCalculatorContext: ActionScoped<LayoutCalculatorContext>

    private lateinit var retailerUser: RetailerUserTester

    @BeforeEach
    fun setUp() {
        retailerUser = retailerUserTesterFactory.create()
    }

    @Test
    fun `layout translator translates keys as expected in the jobs`() {
        retailerUser.inSession {
            actionScopedLayoutCalculatorContext.get().runCalculator {
                assertThat(layoutElementTranslator.get("categories.categories_for_you"))
                    .isEqualTo("[%%categories.categories_for_you%%]")
                val countryBrand = layoutElementTranslator.get("brand_view.shipping_details.modal.shipping_country", "[%%brand_view.promo.cta.learn_more%%]")
                assertThat(
                    layoutElementTranslator.get(
                        "european_local_discount.slim_category_banner_copy",
                        countryBrand,
                        8,
                    ),
                )
                    .isEqualTo(
                        "[%%european_local_discount.slim_category_banner_copy|" +
                            "[%%brand_view.shipping_details.modal.shipping_country|[%%brand_view.promo.cta.learn_more%%]%%]|8%%]",
                    )
                // nested translation in params

                assertThat(
                    layoutElementTranslator.get(
                        "european_local_discount.slim_category_banner_copy",
                        8,
                        countryBrand,
                    ),
                ).isEqualTo(
                    "[%%european_local_discount.slim_category_banner_copy|8|" +
                        "[%%brand_view.shipping_details.modal.shipping_country|[%%brand_view.promo.cta.learn_more%%]%%]%%]",
                )
            }
        }
    }

    @Test
    fun `layout translator translates elements`() {
        val element = LayoutElement(
            mainText = "[%%categories.categories_for_you%%]",
            descriptionText = "[%%european_local_discount.slim_category_banner_copy|" +
                "[%%brand_view.shipping_details.modal.shipping_country|[%%brand_view.promo.cta.learn_more%%]%%]|8%%]",
            ctaText = "[%%european_local_discount.slim_category_banner_copy|8|" +
                "[%%brand_view.shipping_details.modal.shipping_country|[%%brand_view.promo.cta.learn_more%%]%%]%%]",
        )
        retailerUser.inSession {
            with(layoutElementTranslator.translate(element)!!) {
                assertThat(mainText).isEqualTo("Categories for you")
                assertThat(descriptionText).isEqualTo("Get Shipping country: Learn more.% off 8.")
                assertThat(ctaText).isEqualTo("Get 8% off Shipping country: Learn more..")
            }
        }
    }

    @Test
    fun `old translation start element still works for now`() {
        val element = LayoutElement(
            mainText = "[categories.categories_for_you]",
            descriptionText = "[layout.category_page_new_brands.title]",
            ctaText = "[european_local_discount.slim_category_banner_copy|8|" +
                "[brand_view.shipping_details.modal.shipping_country|[brand_view.promo.cta.learn_more]]]",
        )
        retailerUser.inSession {
            with(layoutElementTranslator.translate(element)!!) {
                assertThat(mainText).isEqualTo("Categories for you")
                assertThat(descriptionText).isEqualTo("New brands added this month")
                assertThat(ctaText).isEqualTo("Get 8% off Shipping country: Learn more..")
            }
        }
    }

    @Disabled("this test won't pass until the old way is no longer accepted")
    @Test
    fun `layout translator translates elements with unusual names`() {
        val element = LayoutElement(
            mainText = "[%%categories.categories_for_you%%]",
            descriptionText = "[%%layout.category_page_new_brands.title%%]",
            ctaText = "[%%european_local_discount.slim_category_banner_copy|8|[UK]%%]",
        )
        retailerUser.inSession {
            with(layoutElementTranslator.translate(element)!!) {
                assertThat(mainText).isEqualTo("Categories for you")
                assertThat(descriptionText).isEqualTo("New brands added this month")
                assertThat(ctaText).isEqualTo("Get 8% off [UK].")
            }
        }
    }

    @Test
    fun `layout translator translates retailer names that contain both start and end characters`() {
        val element = LayoutElement(
            mainText = "[fill]anthropie",
        )
        retailerUser.inSession {
            with(layoutElementTranslator.translate(element)!!) {
                assertThat(mainText).isEqualTo("[fill]anthropie")
            }
        }
    }

    @Test
    fun `layout translator does not fail inf the param length is zero`() {
        val element = LayoutElement(
            descriptionText = "[%%layout.recently_viewed_multi_user.main|%%]",
        )
        retailerUser.inSession {
            with(layoutElementTranslator.translate(element)!!) {
                assertThat(descriptionText).isEqualTo("Welcome back, !")
            }
        }
    }

    @Test
    fun `layout translator will log error when there is a bad translation key`() {
        val element = LayoutElement(
            descriptionText = "[%%layout.bad_translation_key|%%]",
        )
        retailerUser.inSession {
            assertThat(layoutElementTranslator.translate(element)).isNull()
            assertThat(TestErrorAppender.takeLastEntry()!!.message)
                .isEqualTo("Missing translation for layout element: $element")
        }
    }
}
