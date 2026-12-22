package com.faire.catalogs.post_transaction_work

/** [PostTransactionWorkOrigin] values for framework tests that publish work without a real adopter. */
enum class TestPostTransactionWorkOrigin(override val label: String) : PostTransactionWorkOrigin {
    TEST("test_origin"),
    OTHER_TEST("other_test_origin"),
}
