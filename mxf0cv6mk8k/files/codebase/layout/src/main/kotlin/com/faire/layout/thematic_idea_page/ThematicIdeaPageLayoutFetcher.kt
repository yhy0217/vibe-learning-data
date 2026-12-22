package com.faire.layout.thematic_idea_page

import com.faire.proto.data.ThematicIdeaPageLayoutRequest
import com.faire.proto.data.ViewLayout
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Fetches the layout for the thematic idea detail page.
 */
@Singleton
class ThematicIdeaPageLayoutFetcher @Inject internal constructor(
    private val thematicIdeaPageLayoutCompiler: ThematicIdeaPageLayoutCompiler,
) {
    fun getSDUIPage(identifier: String, ideaToken: String?): ViewLayout =
        thematicIdeaPageLayoutCompiler.getSDUIPage(
            identifier = identifier,
            request = ThematicIdeaPageLayoutRequest(ideaToken = ideaToken),
        )
}
