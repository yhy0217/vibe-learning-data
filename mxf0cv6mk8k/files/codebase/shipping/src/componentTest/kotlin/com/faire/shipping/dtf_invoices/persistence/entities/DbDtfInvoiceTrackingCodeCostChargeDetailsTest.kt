package com.faire.shipping.dtf_invoices.persistence.entities

import com.faire.common.Token
import com.faire.common.TokenType.DTF_INVOICE_TRACKING_CODE_COST
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.CrdbReadWrite
import com.faire.persistence.FaireCockroachDbPersistenceTestRule
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.UnsafeTransactor
import com.faire.persistence.createYawnCriteria
import com.faire.session.TestWriteModeAdjudicatorModule
import com.faire.shipments.ShippingAppName.SHIPPING_CRDB_MIGRATION_PATH
import com.faire.shipments.ShippingCrdbSchemaSuppressionsModule
import com.faire.test.FaireTestRule
import com.google.gson.JsonParser
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.hibernate.exception.ConstraintViolationException
import org.junit.Rule
import org.junit.Test
import javax.persistence.PersistenceException

private const val CHARGE_DETAILS_QUERY = "SELECT charge_details FROM dtf_invoice_tracking_code_cost_charge_details " +
    "WHERE dtf_invoice_tracking_code_cost_token = :token"
private const val INSERT_CHARGE_DETAILS_QUERY = "INSERT INTO dtf_invoice_tracking_code_cost_charge_details " +
    "(dtf_invoice_tracking_code_cost_token, charge_details) VALUES (:token, :chargeDetails)"
private val CHARGE_DETAILS = DtfInvoiceCostChargeDetails(
    fees = listOf(
        DtfInvoiceCostFee(code = "BRK 405", name = "Disbursement Fee", amountMinor = 882L),
        DtfInvoiceCostFee(code = null, name = "Storage Fee", amountMinor = 5697L),
    ),
    duties = listOf(DtfInvoiceCostDuty(code = "GOV 201", name = "Duty Amount", amountMinor = 2685L)),
    taxes = listOf(
        DtfInvoiceCostTax(code = "GOV 205", name = "Value Added Tax", amountMinor = 1938L),
        DtfInvoiceCostTax(code = null, name = "Original VAT", amountMinor = 0L),
    ),
)

@TagProductArea(ProductArea.DUTIES)
internal class DbDtfInvoiceTrackingCodeCostChargeDetailsTest {
    @get:Rule
    val rule: FaireTestRule = FaireCockroachDbPersistenceTestRule.Builder()
        .withMigrationResourcePath(SHIPPING_CRDB_MIGRATION_PATH)
        .extraModules(
            ShippingDtfInvoiceCostEntitiesModule,
            DtfInvoiceCostPublishingTestModule,
            ShippingCrdbSchemaSuppressionsModule,
            TestWriteModeAdjudicatorModule,
        )
        .build()

    @Inject
    private lateinit var factory: DbDtfInvoiceTrackingCodeCostChargeDetails.Factory

    @Inject
    @CrdbReadWrite
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var unsafeTransactor: UnsafeTransactor

    @Test
    fun `charge details round-trip with their cost token`() {
        val costToken = Token.generate<DTF_INVOICE_TRACKING_CODE_COST>()

        transactor.callPrimary { factory.create(it, costToken, CHARGE_DETAILS) }

        val saved = transactor.callPrimaryReadOnly { findAll(it, costToken) }.single()
        assertThat(saved.dtfInvoiceTrackingCodeCostToken).isEqualTo(costToken)
        assertThat(saved.chargeDetails).isEqualTo(CHARGE_DETAILS)
        assertThat(saved.version).isEqualTo(0L)
    }

    @Test
    fun `charge details are stored as snake case JSON that leaves out a missing code`() {
        val costToken = Token.generate<DTF_INVOICE_TRACKING_CODE_COST>()

        transactor.callPrimary { factory.create(it, costToken, CHARGE_DETAILS) }

        val json = unsafeTransactor.callUnsafeReadOnlyTransaction { session ->
            session.unsafeGetNativeResultListParameterized<String>(CHARGE_DETAILS_QUERY, mapOf("token" to costToken.id))
        }.single()
        assertThat(JsonParser.parseString(json)).isEqualTo(
            JsonParser.parseString(
                """
                {"fees": [
                  {"code": "BRK 405", "name": "Disbursement Fee", "amount_minor": 882},
                  {"name": "Storage Fee", "amount_minor": 5697}
                ],
                "duties": [
                  {"code": "GOV 201", "name": "Duty Amount", "amount_minor": 2685}
                ],
                "taxes": [
                  {"code": "GOV 205", "name": "Value Added Tax", "amount_minor": 1938},
                  {"name": "Original VAT", "amount_minor": 0}
                ]}
                """,
            ),
        )
    }

    @Test
    fun `charge details stored with fees only read back with no duties and no taxes`() {
        val costToken = Token.generate<DTF_INVOICE_TRACKING_CODE_COST>()
        unsafeTransactor.callUnsafeWriteTransaction { session ->
            session.unsafeCreateNativeQuery<Any>(INSERT_CHARGE_DETAILS_QUERY)
                .setParameter("token", costToken.id)
                .setParameter("chargeDetails", """{"fees":[{"code":"BRK 405","name":"Disbursement Fee","amount_minor":882}]}""")
                .executeUpdate()
        }

        val saved = transactor.callPrimaryReadOnly { findAll(it, costToken) }.single()

        assertThat(saved.chargeDetails).isEqualTo(
            DtfInvoiceCostChargeDetails(
                fees = listOf(DtfInvoiceCostFee(code = "BRK 405", name = "Disbursement Fee", amountMinor = 882L)),
                duties = listOf(),
                taxes = listOf(),
            ),
        )
    }

    @Test
    fun `a second charge details row for the same cost violates the primary key`() {
        val costToken = Token.generate<DTF_INVOICE_TRACKING_CODE_COST>()
        transactor.callPrimary { factory.create(it, costToken, CHARGE_DETAILS) }

        assertThatThrownBy {
            transactor.callPrimary { factory.create(it, costToken, DtfInvoiceCostChargeDetails(fees = listOf())) }
        }.isInstanceOf(PersistenceException::class.java)
            .hasCauseInstanceOf(ConstraintViolationException::class.java)

        assertThat(transactor.callPrimaryReadOnly { findAll(it, costToken) }.map { it.chargeDetails })
            .containsExactly(CHARGE_DETAILS)
    }

    private fun findAll(
        session: ReadSession,
        costToken: Token<DTF_INVOICE_TRACKING_CODE_COST>,
    ): List<DbDtfInvoiceTrackingCodeCostChargeDetails> =
        session.createYawnCriteria(DbDtfInvoiceTrackingCodeCostChargeDetailsTable) {
            addEq(it.dtfInvoiceTrackingCodeCostToken, costToken)
        }.list()
}
