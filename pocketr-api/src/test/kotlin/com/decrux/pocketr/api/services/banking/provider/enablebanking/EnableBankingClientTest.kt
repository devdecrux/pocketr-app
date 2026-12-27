package com.decrux.pocketr.api.services.banking.provider.enablebanking

import com.decrux.pocketr.api.services.banking.BankTestKeys
import com.decrux.pocketr.api.services.banking.provider.BankProviderErrorCode
import com.decrux.pocketr.api.services.banking.provider.BankProviderException
import com.decrux.pocketr.api.services.banking.provider.ProviderAccount
import com.decrux.pocketr.api.services.banking.provider.ProviderAccounts
import com.decrux.pocketr.api.services.banking.provider.PsuHeaders
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.web.client.RestClient
import java.math.BigDecimal
import java.net.InetSocketAddress
import java.time.Instant
import java.time.LocalDate

@DisplayName("EnableBankingClient")
class EnableBankingClientTest {
    private class Recorded(
        val method: String,
        val path: String,
        val query: String?,
        val headers: Map<String, String>,
        val body: String,
    )

    private data class Reply(
        val status: Int,
        val body: String,
    )

    private lateinit var server: HttpServer
    private lateinit var client: EnableBankingClient
    private val credentials = mapOf("applicationId" to "app-1", "privateKeyPem" to BankTestKeys.pkcs8Pem())
    private val dateFrom = LocalDate.of(2026, 2, 1)
    private val dateTo = LocalDate.of(2026, 2, 28)
    private val requests = mutableListOf<Recorded>()
    private val replies = ArrayDeque<Reply>()

    @BeforeEach
    fun setUp() {
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { exchange -> handle(exchange) }
        server.start()

        client = EnableBankingClient(RestClient.builder(), "http://127.0.0.1:${server.address.port}/", EnableBankingJwtSigner())
    }

    @AfterEach
    fun tearDown() {
        server.stop(0)
    }

    private fun handle(exchange: HttpExchange) {
        val headers = exchange.requestHeaders.entries.associate { it.key.lowercase() to it.value.first() }
        val body = exchange.requestBody.readAllBytes().toString(Charsets.UTF_8)
        requests += Recorded(exchange.requestMethod, exchange.requestURI.path, exchange.requestURI.query, headers, body)
        val reply = replies.removeFirst()
        val bytes = reply.body.toByteArray()
        exchange.responseHeaders.add("Content-Type", "application/json")
        exchange.sendResponseHeaders(reply.status, if (bytes.isEmpty()) -1 else bytes.size.toLong())
        if (bytes.isNotEmpty()) exchange.responseBody.write(bytes)
        exchange.close()
    }

    private fun reply(
        status: Int,
        body: String,
    ) = replies.addLast(Reply(status, body))

    private fun page(
        ref: String,
        status: String = "BOOK",
        continuationKey: String? = null,
    ): String {
        val key = continuationKey?.let { ""","continuation_key":"$it"""" } ?: ""
        return """{"transactions":[{"entry_reference":"$ref","transaction_amount":{"amount":"10.00","currency":"EUR"},
            "credit_debit_indicator":"DBIT","status":"$status","booking_date":"2026-03-01","creditor":{"name":"Shop"}}]$key}"""
    }

    @Test
    fun followsContinuationKeyAndKeepsOnlyBookedTransactions() {
        reply(200, page("a", continuationKey = "next/1=="))
        reply(200, page("b", status = "PDNG", continuationKey = "k2"))
        reply(200, page("c"))

        val result = client.fetchBookedTransactions(credentials, "uid-1", dateFrom, dateTo, null)

        assertEquals(listOf("a", "c"), result.map { it.externalRef })
        assertEquals(BigDecimal("-10.00"), result.first().amount)
        assertEquals("Shop", result.first().counterparty)
        assertEquals(3, requests.size)
        assertEquals("/accounts/uid-1/transactions", requests[0].path)
        // Enable Banking requires the same parameters on every page.
        val sameOnEveryPage = "date_from=2026-02-01&date_to=2026-02-28&transaction_status=BOOK"
        assertTrue(requests.all { it.query!!.startsWith(sameOnEveryPage) })
        assertFalse(requests[0].query!!.contains("continuation_key"))
        assertTrue(requests[1].query!!.contains("continuation_key=next/1=="))
        assertTrue(requests.all { it.headers["authorization"]!!.startsWith("Bearer ") })
    }

    @Test
    fun failsInsteadOfReturningAPartialListWhenProviderRepeatsContinuationKey() {
        reply(200, page("a", continuationKey = "same"))
        reply(200, page("b", continuationKey = "same"))

        val ex =
            assertThrows(BankProviderException::class.java) {
                client.fetchBookedTransactions(credentials, "uid-1", dateFrom, dateTo, null)
            }

        assertEquals(BankProviderErrorCode.OTHER, ex.code)
        assertEquals(2, requests.size)
    }

    @Test
    fun acceptsAStatementEndingOnTheLastAllowedPageButFailsWhenMoreRemain() {
        val maxPages = 200
        repeat(maxPages - 1) { reply(200, page("a$it", continuationKey = "k$it")) }
        reply(200, page("last"))

        val complete = client.fetchBookedTransactions(credentials, "uid-1", dateFrom, dateTo, null)

        assertEquals(maxPages, complete.size)
        assertEquals("last", complete.last().externalRef)

        repeat(maxPages) { reply(200, page("b$it", continuationKey = "k$it")) }
        val ex =
            assertThrows(BankProviderException::class.java) {
                client.fetchBookedTransactions(credentials, "uid-1", dateFrom, dateTo, null)
            }
        assertEquals(BankProviderErrorCode.OTHER, ex.code)
        assertEquals(2 * maxPages, requests.size)
    }

    @Test
    fun sendsPsuHeadersOnlyWhenProvidedAndSkipsNullValues() {
        reply(200, page("a"))
        reply(200, page("a"))

        client.fetchBookedTransactions(credentials, "uid-1", dateFrom, dateTo, null)
        client.fetchBookedTransactions(
            credentials,
            "uid-1",
            dateFrom,
            dateTo,
            PsuHeaders("203.0.113.9", "Mozilla/5.0", null, "en-US", null),
        )

        assertTrue(requests[0].headers.keys.none { it.startsWith("psu-") })
        assertEquals("203.0.113.9", requests[1].headers["psu-ip-address"])
        assertEquals("Mozilla/5.0", requests[1].headers["psu-user-agent"])
        assertEquals("en-US", requests[1].headers["psu-accept-language"])
        assertNull(requests[1].headers["psu-accept"])
        assertNull(requests[1].headers["psu-accept-encoding"])
    }

    @Test
    fun mapsErrorFieldNotHttpStatus() {
        reply(401, """{"message":"x","code":401,"error":"EXPIRED_SESSION"}""")
        reply(429, """{"message":"x","code":429,"error":"ASPSP_RATE_LIMIT_EXCEEDED"}""")
        reply(422, """{"message":"x","code":422,"error":"WRONG_TRANSACTIONS_PERIOD"}""")
        reply(500, """{"message":"x","code":500,"error":"BRAND_NEW_ERROR"}""")
        reply(502, "<html>bad gateway</html>")

        val codes =
            List(5) {
                assertThrows(BankProviderException::class.java) {
                    client.fetchBookedTransactions(credentials, "uid-1", dateFrom, dateTo, null)
                }
            }

        assertEquals(
            listOf(
                BankProviderErrorCode.SESSION_ENDED,
                BankProviderErrorCode.OTHER,
                BankProviderErrorCode.WRONG_TRANSACTIONS_PERIOD,
                BankProviderErrorCode.OTHER,
                BankProviderErrorCode.OTHER,
            ),
            codes.map { it.code },
        )
    }

    @Test
    fun createSessionMapsAccountsAndValidity() {
        reply(
            200,
            """{"session_id":"s-1","access":{"valid_until":"2026-06-01T10:00:00.000000+00:00"},
            "accounts":[{"uid":"u-1","account_id":{"iban":"BG80BNBG96611020345678"},"product":"Current","currency":"BGN"}]}""",
        )

        val session = client.createSession(credentials, "the-code")

        assertEquals("s-1", session.sessionId)
        assertEquals(Instant.parse("2026-06-01T10:00:00Z"), session.validUntil)
        assertEquals("u-1", session.accounts.single().uid)
        assertEquals("•••• 5678", session.accounts.single().maskedIdentifier)
        assertEquals("POST", requests.single().method)
        assertEquals("""{"code":"the-code"}""", requests.single().body)
    }

    @Test
    fun listsBanksAndStartsAuthorization() {
        reply(200, """{"aspsps":[{"name":"Revolut","country":"BG","maximum_consent_validity":15552000},{"name":"NoCountry"}]}""")
        reply(200, """{"url":"https://bank.example/auth","authorization_id":"a"}""")

        val banks = client.listBanks(credentials, "BG")
        val url =
            client.startAuthorization(
                credentials + ("redirectUrl" to "https://app.example/cb"),
                "Revolut",
                "BG",
                Instant.parse("2026-06-01T10:00:00Z"),
                "state-1",
            )

        assertEquals(1, banks.size)
        assertEquals(15552000L, banks.single().maximumConsentValiditySeconds)
        assertEquals("psu_type=personal&country=BG", requests[0].query)
        assertEquals("https://bank.example/auth", url)
        assertTrue(requests[1].body.contains(""""valid_until":"2026-06-01T10:00:00Z""""))
        assertTrue(requests[1].body.contains(""""psu_type":"personal""""))
        assertTrue(requests[1].body.contains(""""aspsp":{"name":"Revolut","country":"BG"}"""))
        assertTrue(requests[1].body.contains(""""state":"state-1""""))
        assertTrue(requests[1].body.contains(""""redirect_url":"https://app.example/cb""""))
    }

    @Test
    fun listsTheDistinctCountriesOfAllBanksOnceADay() {
        reply(
            200,
            """{"aspsps":[{"name":"A","country":"de"},{"name":"B","country":"BG"},{"name":"C","country":"DE"},{"name":"D"}]}""",
        )

        val first = client.listCountries(credentials)
        val second = client.listCountries(credentials)

        assertEquals(listOf("BG", "DE"), first)
        assertEquals(first, second)
        assertEquals(1, requests.size)
        assertEquals("/aspsps", requests.single().path)
        assertEquals("psu_type=personal", requests.single().query)
    }

    @Test
    fun doesNotCacheAnEmptyCountryList() {
        reply(200, """{"aspsps":[]}""")
        reply(200, """{"aspsps":[{"name":"A","country":"FI"}]}""")

        assertEquals(emptyList<String>(), client.listCountries(credentials))
        assertEquals(listOf("FI"), client.listCountries(credentials))
    }

    @Test
    fun fetchesTheAccountsOfASessionWithItsOwnUidsAndKeys() {
        reply(200, """{"status":"AUTHORIZED","accounts_data":[{"uid":"uid-1","identification_hash":"hash-1"}]}""")
        reply(200, """{"account_id":{"iban":"BG80BNBG96611020345678"},"name":"Main","currency":"EUR","identification_hash":"other"}""")
        val psu = PsuHeaders("203.0.113.7", null, null, null, null)

        val accounts = client.fetchAccounts(credentials, "s-1", psu)

        assertEquals(ProviderAccounts(listOf(ProviderAccount("uid-1", "hash-1", "Main", "EUR", "•••• 5678"))), accounts)
        assertEquals(listOf("/sessions/s-1", "/accounts/uid-1/details"), requests.map { it.path })
        assertEquals("203.0.113.7", requests[1].headers["psu-ip-address"])
    }

    @Test
    fun keepsTheOtherAccountsWhenOneFailsUnlessTheSessionEnded() {
        val session = """{"status":"AUTHORIZED","accounts_data":[{"uid":"uid-1"},{"uid":"uid-2"}]}"""
        reply(200, session)
        reply(400, """{"error":"ASPSP_ERROR"}""")
        reply(200, """{"currency":"EUR"}""")

        val result = client.fetchAccounts(credentials, "s-1", null)

        assertEquals(listOf("uid-2"), result.accounts.map { it.uid })
        assertEquals(setOf("uid-1"), result.failedUids)

        reply(200, session)
        reply(401, """{"error":"EXPIRED_SESSION"}""")
        val ex = assertThrows(BankProviderException::class.java) { client.fetchAccounts(credentials, "s-1", null) }
        assertEquals(BankProviderErrorCode.SESSION_ENDED, ex.code)
    }

    @Test
    fun reportsAnEndedSessionOnlyWhenTheAnswerSaysSo() {
        reply(200, """{"status":"EXPIRED","accounts_data":[]}""")
        reply(200, "{}")

        val codes =
            List(2) {
                assertThrows(BankProviderException::class.java) { client.fetchAccounts(credentials, "s-1", null) }.code
            }

        assertEquals(listOf(BankProviderErrorCode.SESSION_ENDED, BankProviderErrorCode.OTHER), codes)
    }

    @Test
    fun deleteSessionCallsDeleteEndpoint() {
        reply(200, """{"message":"OK"}""")

        client.deleteSession(credentials, "s-1")

        assertEquals("DELETE", requests.single().method)
        assertEquals("/sessions/s-1", requests.single().path)
    }

    @Test
    fun everyCallMapsAnErrorResponse() {
        val withRedirect = credentials + ("redirectUrl" to "https://app.example/cb")
        val calls =
            listOf<() -> Unit>(
                { client.listCountries(credentials) },
                { client.listBanks(credentials, "BG") },
                { client.startAuthorization(withRedirect, "Revolut", "BG", Instant.EPOCH, "state-1") },
                { client.createSession(credentials, "the-code") },
                { client.fetchAccounts(credentials, "s-1", null) },
                { client.deleteSession(credentials, "s-1") },
                { client.fetchBookedTransactions(credentials, "uid-1", dateFrom, dateTo, null) },
            )

        calls.forEach { call ->
            reply(422, """{"message":"x","code":422,"error":"CLOSED_SESSION"}""")
            val ex = assertThrows(BankProviderException::class.java) { call() }
            assertEquals(BankProviderErrorCode.SESSION_ENDED, ex.code)
        }
    }
}
