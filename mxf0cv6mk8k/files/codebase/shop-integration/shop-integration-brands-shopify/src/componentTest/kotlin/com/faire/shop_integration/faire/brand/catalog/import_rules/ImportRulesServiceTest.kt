package com.faire.shop_integration.faire.brand.catalog.import_rules

import com.faire.api.isInstanceOf
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER_POS_BRAND_IMPORT_RULE
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.load
import com.faire.persistence.migrations.TestDatabaseResetter
import com.faire.shop_integration.FieldImportRules
import com.faire.shop_integration.ImportRules
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import com.faire.shop_integration.ImportRule as ImportRuleProto
import com.faire.shop_integration.ImportRuleConditionType as ImportRuleConditionTypeProto
import com.faire.shop_integration.ImportRuleField as ImportRuleFieldProto

private const val TAG_VALUE = "wholesale"
private const val OTHER_TAG_VALUE = "retail"
private const val FIELD_VALUE = "6"
private const val OTHER_FIELD_VALUE = "12"
private const val OTHER_SHOP_ID = "other-shop"

@MiskTest(startService = false)
@TagProductArea(ProductArea.BRAND_SHOPIFY_PREFERENCES)
internal class ImportRulesServiceTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var databaseResetter: TestDatabaseResetter

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var importRuleFactory: DbPosBrandImportRule.Factory

    @Inject
    private lateinit var importRulesService: ImportRulesService

    private lateinit var brandLinkId: Id<DbBrandLink>

    @BeforeEach
    fun setUp() {
        databaseResetter.resetDatabase()
        brandLinkId = shopifySalesChannelBrandLinkTesterBuilder.get().buildBrandTester().getBrandLinkId()
    }

    @Test
    fun `get makes up a default for every supported field when nothing is stored`() {
        assertThat(importRulesService.get(brandLinkId).rules).containsExactly(
            FieldImportRules(field_ = ImportRuleFieldProto.MIN_ORDER_QUANTITY, rules = listOf(defaultRule())),
            FieldImportRules(field_ = ImportRuleFieldProto.CASE_PACK_SIZE, rules = listOf(defaultRule())),
        )
    }

    @Test
    fun `get makes up a case pack default when only minimum order quantity rules are stored`() {
        val defaultToken = createDefaultRule(position = 0)
        val tagToken = createTagRule(position = 1, conditionValue = TAG_VALUE)

        assertThat(importRulesService.get(brandLinkId).rules).containsExactly(
            FieldImportRules(
                field_ = ImportRuleFieldProto.MIN_ORDER_QUANTITY,
                rules = listOf(storedDefaultRule(defaultToken), storedTagRule(tagToken)),
            ),
            FieldImportRules(field_ = ImportRuleFieldProto.CASE_PACK_SIZE, rules = listOf(defaultRule())),
        )
    }

    @Test
    fun `get makes up a minimum order quantity default when only case pack rules are stored`() {
        val tagToken = createTagRule(position = 1, conditionValue = TAG_VALUE, field = ImportRuleField.CASE_PACK_SIZE)
        val defaultToken = createDefaultRule(position = 0, field = ImportRuleField.CASE_PACK_SIZE)

        assertThat(importRulesService.get(brandLinkId).rules).containsExactly(
            FieldImportRules(field_ = ImportRuleFieldProto.MIN_ORDER_QUANTITY, rules = listOf(defaultRule())),
            FieldImportRules(
                field_ = ImportRuleFieldProto.CASE_PACK_SIZE,
                rules = listOf(storedDefaultRule(defaultToken), storedTagRule(tagToken)),
            ),
        )
    }

    @Test
    fun `save of one field leaves the other field's rules untouched`() {
        val moqRules = save(defaultRule(fieldValue = "3"), tagRule())

        val saved = importRulesService.save(
            brandLinkId,
            collectionOf(ImportRuleFieldProto.CASE_PACK_SIZE, defaultRule(), tagRule(fieldValue = OTHER_FIELD_VALUE)),
        )

        assertThat(moqRules(saved)).isEqualTo(moqRules)
        assertThat(casePackRules(saved).map { it.copy(token = null) }).containsExactly(
            defaultRule(),
            tagRule(fieldValue = OTHER_FIELD_VALUE),
        )
        assertThat(storedRuleTokens(includeDeleted = true)).containsExactlyInAnyOrderElementsOf(
            tokensOf(moqRules) + tokensOf(casePackRules(saved)),
        )
    }

    @Test
    fun `save keeps a rule for the same tag in both fields`() {
        val saved = importRulesService.save(
            brandLinkId,
            ImportRules(
                rules = listOf(
                    FieldImportRules(
                        field_ = ImportRuleFieldProto.MIN_ORDER_QUANTITY,
                        rules = listOf(defaultRule(), tagRule(fieldValue = OTHER_FIELD_VALUE)),
                    ),
                    FieldImportRules(
                        field_ = ImportRuleFieldProto.CASE_PACK_SIZE,
                        rules = listOf(defaultRule(), tagRule()),
                    ),
                ),
            ),
        )

        assertThat(moqRules(saved)[1].copy(token = null)).isEqualTo(tagRule(fieldValue = OTHER_FIELD_VALUE))
        assertThat(casePackRules(saved)[1].copy(token = null)).isEqualTo(tagRule())
        assertThat(moqRules(saved)[1].token).isNotEqualTo(casePackRules(saved)[1].token)
        assertThat(importRulesService.get(brandLinkId)).isEqualTo(saved)
    }

    @Test
    fun `save revives only removed rules of the field being saved`() {
        val initialMoqRules = save(defaultRule(), tagRule())
        save(initialMoqRules[0])

        val saved = importRulesService.save(
            brandLinkId,
            collectionOf(ImportRuleFieldProto.CASE_PACK_SIZE, defaultRule(), tagRule()),
        )

        assertThat(casePackRules(saved)[1].token).isNotEqualTo(initialMoqRules[1].token)
        assertThat(moqRules(saved)).containsExactly(initialMoqRules[0])
        val removedMoqRule = transactor.callPrimaryReadOnly { session ->
            PosBrandImportRuleQueries.findByToken(
                session,
                initialMoqRules[1].token!!.toToken<RETAILER_POS_BRAND_IMPORT_RULE>(),
            ).let { it.faireFieldName to it.deleted }
        }
        assertThat(removedMoqRule).isEqualTo(ImportRuleField.MIN_ORDER_QUANTITY to true)
    }

    @Test
    fun `save applies the rule limit to each field separately`() {
        val tagRules = (1..9).map { tagRule(conditionValue = "tag $it") }

        val saved = importRulesService.save(
            brandLinkId,
            ImportRules(
                rules = listOf(
                    FieldImportRules(
                        field_ = ImportRuleFieldProto.MIN_ORDER_QUANTITY,
                        rules = listOf(defaultRule()) + tagRules,
                    ),
                    FieldImportRules(
                        field_ = ImportRuleFieldProto.CASE_PACK_SIZE,
                        rules = listOf(defaultRule()) + tagRules,
                    ),
                ),
            ),
        )

        assertThat(moqRules(saved)).hasSize(10)
        assertThat(casePackRules(saved)).hasSize(10)
        assertThat(storedRuleTokens(includeDeleted = false)).hasSize(20)
    }

    @Test
    fun `get returns stored rules in position order`() {
        val secondTagToken = createTagRule(position = 2, conditionValue = OTHER_TAG_VALUE)
        val defaultToken = createDefaultRule(position = 0)
        val firstTagToken = createTagRule(position = 1, conditionValue = TAG_VALUE)

        assertThat(moqRules(importRulesService.get(brandLinkId)).map { it.token }).containsExactly(
            defaultToken.id,
            firstTagToken.id,
            secondTagToken.id,
        )
    }

    @Test
    fun `get makes up a default when the stored rules have no default at position 0`() {
        val tagToken = createTagRule(position = 1, conditionValue = TAG_VALUE)

        assertThat(moqRules(importRulesService.get(brandLinkId))).containsExactly(
            defaultRule(),
            ImportRuleProto(
                token = tagToken.id,
                conditionType = ImportRuleConditionTypeProto.TAG,
                conditionValue = TAG_VALUE,
                fieldValue = FIELD_VALUE,
            ),
        )
    }

    @Test
    fun `save inserts rules into an empty brand link`() {
        val saved = save(defaultRule(fieldValue = "3"), tagRule(conditionValue = " $TAG_VALUE "))

        assertThat(saved).allSatisfy { assertThat(it.token).isNotNull() }
        assertThat(saved.map { it.copy(token = null) }).containsExactly(
            ImportRuleProto(conditionType = ImportRuleConditionTypeProto.DEFAULT, fieldValue = "3"),
            tagRule(),
        )
        assertThat(moqRules(importRulesService.get(brandLinkId))).isEqualTo(saved)
        assertSingleLiveDefaultAtPositionZero()
    }

    @Test
    fun `save updates a rule by token`() {
        val initial = save(defaultRule(), tagRule())

        val updated = save(
            initial[0],
            initial[1].copy(conditionValue = OTHER_TAG_VALUE, fieldValue = OTHER_FIELD_VALUE),
        )

        assertThat(updated).containsExactly(
            initial[0],
            initial[1].copy(conditionValue = OTHER_TAG_VALUE, fieldValue = OTHER_FIELD_VALUE),
        )
        assertThat(storedRuleTokens(includeDeleted = true)).containsExactlyInAnyOrderElementsOf(tokensOf(initial))
        assertSingleLiveDefaultAtPositionZero()
    }

    @Test
    fun `save soft deletes a stored rule whose token is not sent`() {
        val initial = save(defaultRule(), tagRule(), tagRule(conditionValue = OTHER_TAG_VALUE))

        val saved = save(initial[0], initial[1])

        assertThat(saved).containsExactly(initial[0], initial[1])
        assertThat(storedRuleTokens(includeDeleted = false)).containsExactlyInAnyOrderElementsOf(tokensOf(saved))
        assertThat(storedRuleTokens(includeDeleted = true)).containsExactlyInAnyOrderElementsOf(tokensOf(initial))
        assertSingleLiveDefaultAtPositionZero()
    }

    @Test
    fun `save reorders rules`() {
        val initial = save(defaultRule(), tagRule(), tagRule(conditionValue = OTHER_TAG_VALUE))

        val saved = save(initial[0], initial[2], initial[1])

        assertThat(saved).containsExactly(initial[0], initial[2], initial[1])
        assertSingleLiveDefaultAtPositionZero()
    }

    @Test
    fun `save of only an empty default clears the field to its default`() {
        val initial = save(defaultRule(fieldValue = "3"), tagRule(), tagRule(conditionValue = OTHER_TAG_VALUE))

        val saved = save(initial[0].copy(fieldValue = null))

        assertThat(saved).containsExactly(initial[0].copy(fieldValue = null))
        assertThat(storedRuleTokens(includeDeleted = false)).containsExactly(initial[0].token!!)
        assertSingleLiveDefaultAtPositionZero()
    }

    @Test
    fun `save revives a removed tag re-added in a different case with its old token`() {
        val initial = save(defaultRule(), tagRule(conditionValue = "Sale"))
        save(initial[0])

        val saved = save(initial[0], tagRule(conditionValue = "SALE", fieldValue = OTHER_FIELD_VALUE))

        assertThat(saved).containsExactly(
            initial[0],
            initial[1].copy(conditionValue = "SALE", fieldValue = OTHER_FIELD_VALUE),
        )
        assertThat(storedRuleTokens(includeDeleted = true)).containsExactlyInAnyOrderElementsOf(tokensOf(initial))
        assertSingleLiveDefaultAtPositionZero()
    }

    @Test
    fun `save swaps the tags of two rules`() {
        val initial = save(defaultRule(), tagRule(), tagRule(conditionValue = OTHER_TAG_VALUE))

        val saved = save(
            initial[0],
            initial[1].copy(conditionValue = OTHER_TAG_VALUE),
            initial[2].copy(conditionValue = TAG_VALUE),
        )

        assertThat(saved).containsExactly(
            initial[0],
            initial[1].copy(conditionValue = OTHER_TAG_VALUE),
            initial[2].copy(conditionValue = TAG_VALUE),
        )
        assertSingleLiveDefaultAtPositionZero()
    }

    @Test
    fun `save renames a rule to the tag of a removed rule`() {
        val initial = save(defaultRule(), tagRule(), tagRule(conditionValue = OTHER_TAG_VALUE))
        save(initial[0], initial[1])

        val saved = save(initial[0], initial[1].copy(conditionValue = OTHER_TAG_VALUE))

        assertThat(saved).containsExactly(initial[0], initial[1].copy(conditionValue = OTHER_TAG_VALUE))
        assertThat(storedRuleTokens(includeDeleted = true)).containsExactlyInAnyOrderElementsOf(tokensOf(initial))
        val removedRule = transactor.callPrimaryReadOnly { session ->
            PosBrandImportRuleQueries.findByToken(session, initial[2].token!!.toToken<RETAILER_POS_BRAND_IMPORT_RULE>())
                .let { it.deleted to it.conditionValue }
        }
        assertThat(removedRule).isEqualTo(true to null)
        assertSingleLiveDefaultAtPositionZero()
    }

    @Test
    fun `save reuses the stored default for a default sent without a token`() {
        val initial = save(defaultRule(fieldValue = "3"))

        val saved = save(defaultRule(fieldValue = "5"), tagRule())

        assertThat(saved[0]).isEqualTo(initial[0].copy(fieldValue = "5"))
        assertThat(storedRuleTokens(includeDeleted = true)).containsExactlyInAnyOrderElementsOf(tokensOf(saved))
        assertSingleLiveDefaultAtPositionZero()
    }

    @Test
    fun `save leaves a field that is not sent unchanged`() {
        val initial = save(defaultRule(), tagRule())

        val saved = importRulesService.save(brandLinkId, ImportRules())

        assertThat(moqRules(saved)).isEqualTo(initial)
        assertThat(storedRuleTokens(includeDeleted = true)).containsExactlyInAnyOrderElementsOf(tokensOf(initial))
        assertSingleLiveDefaultAtPositionZero()
    }

    @Test
    fun `save rejects a token from another brand link`() {
        val otherBrandLinkId = shopifySalesChannelBrandLinkTesterBuilder.get()
            .shopifyStoreId(OTHER_SHOP_ID)
            .buildBrandTester()
            .getBrandLinkId()
        val otherTagToken = moqRules(
            importRulesService.save(otherBrandLinkId, collectionOf(defaultRule(), tagRule())),
        )[1].token!!
        val initial = save(defaultRule())

        assertThatThrownBy {
            save(initial[0], tagRule().copy(token = otherTagToken))
        }.isInstanceOf<ImportRulesValidationException>().hasMessage(
            "Rule 1 of MIN_ORDER_QUANTITY has token $otherTagToken, which is not a live rule of MIN_ORDER_QUANTITY",
        )
        assertThat(storedRuleTokens(includeDeleted = true)).containsExactlyInAnyOrderElementsOf(tokensOf(initial))
        assertSingleLiveDefaultAtPositionZero()
    }

    @Test
    fun `createMissingDefaults gives a new link a default of 1 for every field`() {
        createMissingDefaults()

        assertThat(storedDefaults()).containsExactlyInAnyOrder(
            StoredDefault(field = ImportRuleField.MIN_ORDER_QUANTITY, position = 0, fieldValue = "1"),
            StoredDefault(field = ImportRuleField.CASE_PACK_SIZE, position = 0, fieldValue = "1"),
        )
    }

    @Test
    fun `createMissingDefaults uses the link's default case size for the case pack default`() {
        transactor.callPrimary { session -> session.load(brandLinkId).defaultCaseSize = 6 }

        createMissingDefaults()

        assertThat(storedDefaults()).containsExactlyInAnyOrder(
            StoredDefault(field = ImportRuleField.MIN_ORDER_QUANTITY, position = 0, fieldValue = "1"),
            StoredDefault(field = ImportRuleField.CASE_PACK_SIZE, position = 0, fieldValue = "6"),
        )
    }

    @Test
    fun `createMissingDefaults leaves an existing default untouched and creates nothing when run again`() {
        val defaultToken = createDefaultRule(position = 0)

        val firstRunFields = createMissingDefaults()
        val tokensAfterFirstRun = storedRuleTokens(includeDeleted = true)
        val secondRunFields = createMissingDefaults()

        assertThat(firstRunFields).containsExactly(ImportRuleField.CASE_PACK_SIZE)
        assertThat(secondRunFields).isEmpty()
        assertThat(storedRuleTokens(includeDeleted = true)).containsExactlyInAnyOrderElementsOf(tokensAfterFirstRun)
        assertThat(moqRules(importRulesService.get(brandLinkId))).containsExactly(storedDefaultRule(defaultToken))
    }

    @Test
    fun `save after createMissingDefaults reuses the created default`() {
        createMissingDefaults()
        val createdDefaultToken = moqRules(importRulesService.get(brandLinkId)).single().token

        val saved = save(defaultRule(fieldValue = "3"), tagRule())

        assertThat(saved[0]).isEqualTo(defaultRule(fieldValue = "3").copy(token = createdDefaultToken))
        assertThat(storedDefaults()).containsExactlyInAnyOrder(
            StoredDefault(field = ImportRuleField.MIN_ORDER_QUANTITY, position = 0, fieldValue = "3"),
            StoredDefault(field = ImportRuleField.CASE_PACK_SIZE, position = 0, fieldValue = "1"),
        )
    }

    private fun save(vararg rules: ImportRuleProto): List<ImportRuleProto> {
        return moqRules(importRulesService.save(brandLinkId, collectionOf(*rules)))
    }

    private fun collectionOf(vararg rules: ImportRuleProto): ImportRules {
        return collectionOf(ImportRuleFieldProto.MIN_ORDER_QUANTITY, *rules)
    }

    private fun collectionOf(field: ImportRuleFieldProto, vararg rules: ImportRuleProto): ImportRules {
        return ImportRules(rules = listOf(FieldImportRules(field_ = field, rules = rules.toList())))
    }

    private fun moqRules(collection: ImportRules): List<ImportRuleProto> {
        return rulesOf(collection, ImportRuleFieldProto.MIN_ORDER_QUANTITY)
    }

    private fun casePackRules(collection: ImportRules): List<ImportRuleProto> {
        return rulesOf(collection, ImportRuleFieldProto.CASE_PACK_SIZE)
    }

    private fun rulesOf(collection: ImportRules, field: ImportRuleFieldProto): List<ImportRuleProto> {
        return collection.rules.single { it.field_ == field }.rules
    }

    private fun storedDefaultRule(token: Token<RETAILER_POS_BRAND_IMPORT_RULE>): ImportRuleProto {
        return defaultRule(fieldValue = FIELD_VALUE).copy(token = token.id)
    }

    private fun storedTagRule(token: Token<RETAILER_POS_BRAND_IMPORT_RULE>): ImportRuleProto {
        return tagRule().copy(token = token.id)
    }

    private fun tokensOf(rules: List<ImportRuleProto>): List<String> = rules.map { it.token!! }

    private fun defaultRule(fieldValue: String? = null): ImportRuleProto {
        return ImportRuleProto(conditionType = ImportRuleConditionTypeProto.DEFAULT, fieldValue = fieldValue)
    }

    private fun tagRule(conditionValue: String = TAG_VALUE, fieldValue: String = FIELD_VALUE): ImportRuleProto {
        return ImportRuleProto(
            conditionType = ImportRuleConditionTypeProto.TAG,
            conditionValue = conditionValue,
            fieldValue = fieldValue,
        )
    }

    private fun createDefaultRule(
        position: Int,
        field: ImportRuleField = ImportRuleField.MIN_ORDER_QUANTITY,
    ): Token<RETAILER_POS_BRAND_IMPORT_RULE> {
        return createRule(
            position = position,
            conditionType = ImportRuleConditionType.DEFAULT,
            conditionValue = null,
            field = field,
        )
    }

    private fun createTagRule(
        position: Int,
        conditionValue: String,
        field: ImportRuleField = ImportRuleField.MIN_ORDER_QUANTITY,
    ): Token<RETAILER_POS_BRAND_IMPORT_RULE> {
        return createRule(
            position = position,
            conditionType = ImportRuleConditionType.TAG,
            conditionValue = conditionValue,
            field = field,
        )
    }

    private fun createRule(
        position: Int,
        conditionType: ImportRuleConditionType,
        conditionValue: String?,
        field: ImportRuleField,
    ): Token<RETAILER_POS_BRAND_IMPORT_RULE> {
        return transactor.callPrimary { session ->
            importRuleFactory.create(
                session = session,
                dbBrandLink = session.load(brandLinkId),
                position = position,
                conditionType = conditionType,
                conditionValue = conditionValue,
                faireFieldName = field,
                faireFieldValue = FIELD_VALUE,
            ).token
        }
    }

    private fun storedRuleTokens(includeDeleted: Boolean): List<String> {
        return transactor.callPrimaryReadOnly { session ->
            session.createYawnCriteria(DbPosBrandImportRuleTable) { rules ->
                addEq(rules.brandLink.foreignKey, brandLinkId)
                if (!includeDeleted) {
                    addEq(rules.deleted, false)
                }
            }.list().map { it.token.id }
        }
    }

    private fun createMissingDefaults(): List<ImportRuleField> {
        return transactor.callPrimary { session ->
            importRulesService.createMissingDefaults(session, session.load(brandLinkId))
        }
    }

    private fun storedDefaults(): List<StoredDefault> {
        return transactor.callPrimaryReadOnly { session ->
            PosBrandImportRuleQueries.findActiveByBrandLinkId(session, brandLinkId)
                .filter { it.conditionType == ImportRuleConditionType.DEFAULT }
                .map { StoredDefault(field = it.faireFieldName, position = it.position, fieldValue = it.faireFieldValue) }
        }
    }

    private fun assertSingleLiveDefaultAtPositionZero() {
        val liveDefaultPositions = transactor.callPrimaryReadOnly { session ->
            PosBrandImportRuleQueries.findActiveByBrandLinkId(session, brandLinkId)
                .filter { it.conditionType == ImportRuleConditionType.DEFAULT }
                .map { it.faireFieldName to it.position }
        }
        assertThat(liveDefaultPositions).containsExactly(ImportRuleField.MIN_ORDER_QUANTITY to 0)
    }

    private data class StoredDefault(
        val field: ImportRuleField,
        val position: Int,
        val fieldValue: String,
    )
}
