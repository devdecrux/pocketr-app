package com.decrux.pocketr.api.services.banking.provider.enablebanking

import com.decrux.pocketr.api.services.banking.provider.BankDataProvider
import com.decrux.pocketr.api.services.banking.provider.BankProviderErrorCode
import com.decrux.pocketr.api.services.banking.provider.BankProviderException
import com.decrux.pocketr.api.services.banking.provider.ProviderAccount
import com.decrux.pocketr.api.services.banking.provider.ProviderAccounts
import com.decrux.pocketr.api.services.banking.provider.ProviderBank
import com.decrux.pocketr.api.services.banking.provider.ProviderSession
import com.decrux.pocketr.api.services.banking.provider.ProviderTransaction
import com.decrux.pocketr.api.services.banking.provider.PsuHeaders
import com.decrux.pocketr.api.services.banking.provider.enablebanking.EnableBankingClient.Companion.COUNTRIES_TTL
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Value
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatusCode
import org.springframework.http.MediaType
import org.springframework.http.client.ClientHttpResponse
import org.springframework.http.client.SimpleClientHttpRequestFactory
import org.springframework.stereotype.Component
import org.springframework.web.client.RestClient
import org.springframework.web.client.RestClientException
import org.springframework.web.client.body
import tools.jackson.module.kotlin.jacksonObjectMapper
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.concurrent.ConcurrentHashMap

/**
 * Enable Banking (https://enablebanking.com/docs/api/reference/) implementation of [BankDataProvider].
 * Errors are mapped from the response body `error` field, never from the HTTP status.
 */
@Component
class EnableBankingClient(
    restClientBuilder: RestClient.Builder,
    @Value("\${pocketr.banking.enable-banking.base-url}")
    baseUrl: String,
    private val jwtSigner: EnableBankingJwtSigner,
) : BankDataProvider {
    // Clone: the shared builder bean must keep its short timeouts for other clients.
    private val restClient =
        restClientBuilder
            .clone()
            .baseUrl(baseUrl.trimEnd('/'))
            .requestFactory(
                SimpleClientHttpRequestFactory().apply {
                    setConnectTimeout(CONNECT_TIMEOUT)
                    setReadTimeout(READ_TIMEOUT)
                },
            ).defaultStatusHandler(HttpStatusCode::isError) { _, response -> throwProviderError(response) }
            .build()

    private val errorMapper = jacksonObjectMapper()
    private val enableBankingSettings = EnableBankingSettings(jwtSigner)

    /** Country lists by application id: the full bank list behind them is large and changes rarely. */
    private val countriesCache = ConcurrentHashMap<String, CachedCountries>()

    override val id = PROVIDER_ID

    override fun mergeSettings(
        stored: Map<String, String>?,
        update: Map<String, String?>,
    ) = enableBankingSettings.merge(stored, update)

    override fun publicSettings(settings: Map<String, String>) = enableBankingSettings.publicView(settings)

    override fun redirectUrl(settings: Map<String, String>) = requiredSetting(settings, EnableBankingSettings.REDIRECT_URL)

    /**
     * The countries are the distinct countries of all personal banks available to the application (`GET /aspsps`
     * without a country), so they follow Enable Banking's coverage without a list in Pocketr. Cached per application id for
     * [COUNTRIES_TTL].
     */
    override fun listCountries(settings: Map<String, String>): List<String> {
        val applicationId = requiredSetting(settings, EnableBankingSettings.APPLICATION_ID)
        val now = Instant.now()
        countriesCache[applicationId]?.takeIf { now.isBefore(it.expiresAt) }?.let { return it.codes }
        val codes =
            fetchASPSPs(settings)
                .mapNotNull {
                    it.country
                        ?.trim()
                        ?.uppercase()
                        ?.takeIf(String::isNotEmpty)
                }.distinct()
                .sorted()
        // An empty answer is not cached, so a passing provider hiccup does not hide every country for a day.
        if (codes.isNotEmpty()) countriesCache[applicationId] = CachedCountries(codes, now.plus(COUNTRIES_TTL))
        return codes
    }

    override fun listBanks(
        settings: Map<String, String>,
        country: String,
    ): List<ProviderBank> = fetchASPSPs(settings, country).mapNotNull(EnableBankingMapper::toBank)

    /** The banks of one [country], or of all countries when it is null. */
    private fun fetchASPSPs(
        settings: Map<String, String>,
        country: String? = null,
    ): List<EBASPSP> =
        call {
            restClient
                .get()
                .uri { builder ->
                    builder.path("/aspsps").queryParam("psu_type", PERSONAL_PSU_TYPE)
                    if (country != null) builder.queryParam("country", country)
                    builder.build()
                }.headers { authorize(it, settings) }
                .retrieve()
                .body<EBASPSPsResponse>()
        }?.aspsps.orEmpty()

    override fun startAuthorization(
        settings: Map<String, String>,
        bankName: String,
        bankCountry: String,
        validUntil: Instant,
        state: String,
    ): String {
        val request =
            EBAuthRequest(
                access = EBAccess(AUTH_TIMESTAMP.format(validUntil.truncatedTo(ChronoUnit.SECONDS).atOffset(ZoneOffset.UTC))),
                aspsp = EBASPSPRef(bankName, bankCountry),
                state = state,
                redirectUrl = redirectUrl(settings),
            )
        val response =
            call {
                restClient
                    .post()
                    .uri("/auth")
                    .headers { authorize(it, settings) }
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(request)
                    .retrieve()
                    .body<EBAuthResponse>()
            }
        return response?.url?.takeIf { it.isNotBlank() }
            ?: throw BankProviderException(BankProviderErrorCode.OTHER, "Enable Banking /auth returned no url")
    }

    override fun createSession(
        settings: Map<String, String>,
        code: String,
    ): ProviderSession {
        val response =
            call {
                restClient
                    .post()
                    .uri("/sessions")
                    .headers { authorize(it, settings) }
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(EBSessionRequest(code))
                    .retrieve()
                    .body<EBSessionResponse>()
            }
        val sessionId = response?.sessionId?.takeIf { it.isNotBlank() }
        val validUntil = EnableBankingMapper.parseInstant(response?.access?.validUntil)
        if (sessionId == null || validUntil == null) {
            throw BankProviderException(
                BankProviderErrorCode.OTHER,
                "Enable Banking /sessions response is missing session_id or access.valid_until",
            )
        }
        return ProviderSession(
            sessionId = sessionId,
            validUntil = validUntil,
            accounts = response.accounts.mapNotNull(EnableBankingMapper::toAccount),
        )
    }

    override fun fetchAccounts(
        settings: Map<String, String>,
        sessionId: String,
        psu: PsuHeaders?,
    ): ProviderAccounts {
        val info =
            call {
                restClient
                    .get()
                    .uri("/sessions/{id}", sessionId)
                    .headers { authorize(it, settings) }
                    .retrieve()
                    .body<EBSessionInfo>()
            }
        // Without a status the answer is incomplete, which does not prove that the session ended.
        if (info?.status == null) throw BankProviderException(BankProviderErrorCode.OTHER, "Enable Banking session has no status")
        // An ended session is a normal answer here, not an error response.
        if (info.status != AUTHORIZED_STATUS) {
            throw BankProviderException(BankProviderErrorCode.SESSION_ENDED, "Enable Banking session is ${info.status}")
        }
        val accounts = info.accountsData.associate { it.uid to fetchAccountOrNull(settings, it, psu) }
        return ProviderAccounts(accounts.values.filterNotNull(), accounts.filterValues { it == null }.keys)
    }

    /** Returns null when the bank fails on this account, e.g. because it is blocked: the others stay usable. */
    private fun fetchAccountOrNull(
        settings: Map<String, String>,
        account: EBSessionAccount,
        psu: PsuHeaders?,
    ): ProviderAccount? {
        val details =
            try {
                call {
                    restClient
                        .get()
                        .uri("/accounts/{uid}/details", account.uid)
                        .headers {
                            authorize(it, settings)
                            applyPsuHeaders(it, psu)
                        }.retrieve()
                        .body<EBAccount>()
                }
            } catch (ex: BankProviderException) {
                if (ex.code == BankProviderErrorCode.SESSION_ENDED) throw ex
                logger.warn("Enable Banking account details failed: {}", ex.message)
                null
            }
        // The session's own ids: they are the ones the pairing and the transaction requests use.
        return details?.copy(uid = account.uid, identificationHash = account.identificationHash)?.let(EnableBankingMapper::toAccount)
    }

    override fun deleteSession(
        settings: Map<String, String>,
        sessionId: String,
    ) {
        call {
            restClient
                .delete()
                .uri("/sessions/{id}", sessionId)
                .headers { authorize(it, settings) }
                .retrieve()
                .toBodilessEntity()
        }
    }

    override fun fetchBookedTransactions(
        settings: Map<String, String>,
        accountUid: String,
        dateFrom: LocalDate,
        dateTo: LocalDate,
        psu: PsuHeaders?,
    ): List<ProviderTransaction> {
        val result = mutableListOf<ProviderTransaction>()
        val seenKeys = mutableSetOf<String>()
        var continuationKey: String? = null
        var pages = 0
        do {
            val key = continuationKey
            val page =
                call {
                    restClient
                        .get()
                        .uri { builder ->
                            builder.path("/accounts/{uid}/transactions")
                            // Enable Banking wants the same parameters again with every continuation key.
                            builder.queryParam("date_from", dateFrom)
                            builder.queryParam("date_to", dateTo)
                            builder.queryParam("transaction_status", BOOKED_STATUS)
                            if (key != null) builder.queryParam("continuation_key", "{key}")
                            builder.build(
                                buildMap<String, Any> {
                                    put("uid", accountUid)
                                    key?.let { put("key", it) }
                                },
                            )
                        }.headers {
                            authorize(it, settings)
                            applyPsuHeaders(it, psu)
                        }.retrieve()
                        .body<EBTransactionsResponse>()
                }
            page?.transactions.orEmpty().mapNotNullTo(result, EnableBankingMapper::toTransaction)
            continuationKey = page?.continuationKey?.takeIf { it.isNotBlank() }
            pages++
            // Guard against a provider that keeps handing back the same or endless keys. Fail instead of returning
            // a partial list: the caller would report the sync as done although rows are missing.
            if (continuationKey != null && (!seenKeys.add(continuationKey) || pages >= MAX_PAGES)) {
                logger.warn("Enable Banking transaction paging aborted after {} pages with more pages remaining", pages)
                throw BankProviderException(
                    BankProviderErrorCode.OTHER,
                    "Enable Banking transaction paging did not finish after $pages pages",
                )
            }
        } while (continuationKey != null)
        return result
    }

    private fun authorize(
        headers: HttpHeaders,
        settings: Map<String, String>,
    ) = headers.setBearerAuth(
        jwtSigner.token(
            requiredSetting(settings, EnableBankingSettings.APPLICATION_ID),
            requiredSetting(settings, EnableBankingSettings.PRIVATE_KEY_PEM),
        ),
    )

    private fun requiredSetting(
        settings: Map<String, String>,
        key: String,
    ): String =
        settings[key]?.takeIf { it.isNotBlank() }
            ?: throw BankProviderException(BankProviderErrorCode.OTHER, "Enable Banking setting is missing: $key")

    private fun applyPsuHeaders(
        headers: HttpHeaders,
        psu: PsuHeaders?,
    ) {
        if (psu == null) return
        mapOf(
            "Psu-Ip-Address" to psu.ipAddress,
            "Psu-User-Agent" to psu.userAgent,
            "Psu-Accept" to psu.accept,
            "Psu-Accept-Language" to psu.acceptLanguage,
            "Psu-Accept-Encoding" to psu.acceptEncoding,
        ).forEach { (name, value) -> if (!value.isNullOrBlank()) headers.set(name, value) }
    }

    private fun throwProviderError(response: ClientHttpResponse): Nothing {
        val status = response.statusCode.value()
        val error =
            try {
                errorMapper.readValue(response.body.readAllBytes(), EBErrorResponse::class.java)
            } catch (_: Exception) {
                null
            }
        val errorCode = EnableBankingMapper.toErrorCode(error?.error)
        // Server log only (never sent to the browser): Enable Banking's own error code and explanation.
        logger.warn(
            "Enable Banking error: HTTP {}, error={}, message={}, detail={}",
            status,
            error?.error,
            error?.message?.take(MAX_LOGGED_ERROR_LENGTH),
            error?.detail?.toString()?.take(MAX_LOGGED_ERROR_LENGTH),
        )
        throw BankProviderException(errorCode, "Enable Banking request failed: $errorCode (HTTP $status)")
    }

    /** Failures without an Enable Banking error response (I/O, timeout, unreadable body) become [BankProviderErrorCode.OTHER]. */
    private fun <T> call(block: () -> T): T =
        try {
            block()
        } catch (ex: RestClientException) {
            throw BankProviderException(BankProviderErrorCode.OTHER, "Enable Banking request failed", ex)
        }

    companion object {
        private const val AUTHORIZED_STATUS = "AUTHORIZED"
        const val PROVIDER_ID = "ENABLE_BANKING"
        private val logger = LoggerFactory.getLogger(EnableBankingClient::class.java)
        private val CONNECT_TIMEOUT: Duration = Duration.ofSeconds(5)
        private val READ_TIMEOUT: Duration = Duration.ofSeconds(15)
        private val AUTH_TIMESTAMP: DateTimeFormatter = DateTimeFormatter.ISO_OFFSET_DATE_TIME
        private const val BOOKED_STATUS = "BOOK"
        private const val MAX_PAGES = 200
        private const val MAX_LOGGED_ERROR_LENGTH = 500
        private val COUNTRIES_TTL: Duration = Duration.ofHours(24)
    }

    private data class CachedCountries(
        val codes: List<String>,
        val expiresAt: Instant,
    )
}
