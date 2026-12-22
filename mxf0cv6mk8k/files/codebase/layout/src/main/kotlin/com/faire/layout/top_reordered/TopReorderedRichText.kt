package com.faire.layout.top_reordered

import com.faire.proto.data.ServerColor
import com.faire.proto.data.TextStyleType
import com.faire.proto.layout.shared.RichText
import com.faire.proto.layout.shared.RichTextDecorator
import com.faire.proto.layout.shared.RichTextSegment

internal object TopReorderedRichText {
    fun richText(
        content: String,
        type: TextStyleType,
        decorators: List<RichTextDecorator> = listOf(),
        textColor: ServerColor? = null,
    ): RichText = RichText(
        segments = listOf(
            RichTextSegment(
                content = content,
                type = type,
                decorators = decorators,
                textColor = textColor,
            ),
        ),
    )
}
