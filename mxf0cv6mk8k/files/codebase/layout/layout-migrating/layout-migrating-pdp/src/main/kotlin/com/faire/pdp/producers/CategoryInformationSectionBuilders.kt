package com.faire.pdp.producers

import com.faire.common.TokenCharGenerators
import com.faire.proto.data.CategoryInformationSubsection
import com.faire.proto.data.TextStyleType
import com.faire.proto.layout.shared.RichText
import com.faire.proto.layout.shared.RichTextDecorator
import com.faire.proto.layout.shared.RichTextSegment

object CategoryInformationSectionBuilders {
    // Randomly generated join key used to tie PETE view events to the analytics data recorded for a
    // section. Mirrors the legacy ProductInformationSubSection.analyticsId generation.
    fun generateAnalyticsId(): String = TokenCharGenerators.SECURE.generate(25)

    fun sectionTitle(content: String): RichText = RichText(
        segments = listOf(
            RichTextSegment(
                content = content,
                type = TextStyleType.PARAGRAPH,
                decorators = listOf(RichTextDecorator.EMPHASIS),
            ),
        ),
    )

    fun faireTextSubsection(content: String): CategoryInformationSubsection = CategoryInformationSubsection(
        faireText = CategoryInformationSubsection.FaireProvidedText(
            text = RichText(
                segments = listOf(
                    RichTextSegment(content = content, type = TextStyleType.PARAGRAPH),
                ),
            ),
        ),
    )

    fun labeledFaireTextSubsection(
        label: String,
        value: String,
        productOptionsToDisplayThisFor: List<String> = listOf(),
    ): CategoryInformationSubsection =
        CategoryInformationSubsection(
            productOptionsToDisplayThisFor = productOptionsToDisplayThisFor,
            faireText = CategoryInformationSubsection.FaireProvidedText(
                text = RichText(
                    segments = listOf(
                        RichTextSegment(
                            content = label,
                            type = TextStyleType.PARAGRAPH,
                            decorators = listOf(RichTextDecorator.EMPHASIS),
                        ),
                        RichTextSegment(content = " $value", type = TextStyleType.PARAGRAPH),
                    ),
                ),
            ),
        )
}
