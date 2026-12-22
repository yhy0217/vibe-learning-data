package com.faire.layout.stores_like_yours

import com.faire.category.CategoryTree
import com.faire.core.session.RequestInformation
import com.faire.core.session.SessionData
import com.faire.layout.UnimplementedLayoutCompilerContext
import com.faire.localization.LocaleKey
import io.mockk.mockk

internal class StoresLikeYoursHubTestContext(
    override val sessionData: SessionData,
    override val localeKey: LocaleKey = LocaleKey.ENGLISH,
    override val navigationTree: CategoryTree = mockk(),
    override val requestInformation: RequestInformation = mockk(relaxed = true),
) : UnimplementedLayoutCompilerContext()
