package com.faire.carts.issues.auto_resolution

import com.faire.core.misk.inject.KAbstractModule
import com.faire.proto.data.CartItemIssue
import com.faire.proto.data.CartItemIssue.Reason.TESTING_ONLY_ISSUE_ONE
import com.faire.proto.data.CartItemIssue.Reason.TESTING_ONLY_ISSUE_TWO

object TestCartItemIssueResolverModule : KAbstractModule() {
    override fun configure() {
        newMapBinder<CartItemIssue.Reason, CartItemIssueResolver>().apply {
            addBinding(TESTING_ONLY_ISSUE_ONE).to<TestCartItemIssueResolver>()
            addBinding(TESTING_ONLY_ISSUE_TWO).to<TestCartItemIssueResolver>()
        }
    }
}
