package com.woocurlee.bookview.config

import jakarta.servlet.http.Cookie
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import java.security.MessageDigest
import java.time.Clock
import java.util.Base64
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.beans.factory.annotation.Value
import org.springframework.security.oauth2.client.web.AuthorizationRequestRepository
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationRequest
import org.springframework.stereotype.Component
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper

/**
 * OAuth2 인가 요청을 쿠키에 담아 두는 저장소 (세션 없음).
 *
 * 쿠키 값은 `v1.<본문>.<서명>` 형식이다. 본문은 인가 요청에 필요한 글자 값만 담은 JSON이고,
 * 서명은 JWT 비밀값에서 용도를 구분해 파생한 키로 계산한 HMAC-SHA256이다.
 * 읽을 때는 길이와 서명을 먼저 확인하고, 통과한 경우에만 본문을 해석한다.
 */
@Component
class CookieOAuth2AuthorizationRequestRepository(
    jwtSecret: String,
    private val clock: Clock,
) : AuthorizationRequestRepository<OAuth2AuthorizationRequest> {
    @Autowired
    constructor(
        @Value("\${jwt.secret}") jwtSecret: String,
    ) : this(jwtSecret, Clock.systemUTC())

    companion object {
        const val COOKIE_NAME = "oauth2_auth_request"
        const val COOKIE_EXPIRE_SECONDS = 180

        /** 브라우저의 쿠키 한도(약 4KB)를 넘는 값은 읽지 않는다. */
        const val MAX_COOKIE_VALUE_LENGTH = 4000

        private const val VERSION = "v1"
        private const val HMAC_ALGORITHM = "HmacSHA256"

        /** JWT 서명 입력(`헤더.본문`)과 겹치지 않도록 '.'이 없는 용도 이름을 쓴다. */
        private const val KEY_PURPOSE = "bookview-oauth2-authorization-request-cookie-v1"

        private val encoder = Base64.getUrlEncoder().withoutPadding()
        private val decoder = Base64.getUrlDecoder()
    }

    private val signingKey = SecretKeySpec(hmac(jwtSecret.toByteArray(), KEY_PURPOSE.toByteArray()), HMAC_ALGORITHM)
    private val jsonMapper = JsonMapper.builder().build()

    override fun loadAuthorizationRequest(request: HttpServletRequest): OAuth2AuthorizationRequest? =
        getCookie(request)?.let { decode(it.value) }

    override fun saveAuthorizationRequest(
        authorizationRequest: OAuth2AuthorizationRequest?,
        request: HttpServletRequest,
        response: HttpServletResponse,
    ) {
        if (authorizationRequest == null) {
            removeCookie(response)
            return
        }
        val value = encode(authorizationRequest)
        check(value.length <= MAX_COOKIE_VALUE_LENGTH) { "OAuth2 인가 요청 쿠키가 너무 큽니다: ${value.length}" }
        val cookie =
            Cookie(COOKIE_NAME, value).apply {
                path = "/"
                isHttpOnly = true
                secure = true
                maxAge = COOKIE_EXPIRE_SECONDS
            }
        response.addCookie(cookie)
    }

    override fun removeAuthorizationRequest(
        request: HttpServletRequest,
        response: HttpServletResponse,
    ): OAuth2AuthorizationRequest? {
        val authRequest = loadAuthorizationRequest(request)
        removeCookie(response)
        return authRequest
    }

    private fun getCookie(request: HttpServletRequest): Cookie? =
        request.cookies?.firstOrNull { it.name == COOKIE_NAME }

    private fun removeCookie(response: HttpServletResponse) {
        val cookie =
            Cookie(COOKIE_NAME, "").apply {
                path = "/"
                isHttpOnly = true
                secure = true
                maxAge = 0
            }
        response.addCookie(cookie)
    }

    private fun encode(request: OAuth2AuthorizationRequest): String {
        val payload =
            mapOf(
                "exp" to clock.instant().epochSecond + COOKIE_EXPIRE_SECONDS,
                "authorizationUri" to request.authorizationUri,
                "clientId" to request.clientId,
                "redirectUri" to request.redirectUri,
                "scopes" to request.scopes.toList(),
                "state" to request.state,
                "additionalParameters" to stringValues(request.additionalParameters),
                "attributes" to stringValues(request.attributes),
                "authorizationRequestUri" to request.authorizationRequestUri,
            )
        val signingInput = "$VERSION.${encoder.encodeToString(jsonMapper.writeValueAsBytes(payload))}"
        return "$signingInput.${encoder.encodeToString(sign(signingInput))}"
    }

    /** 길이, 형식, 서명, 만료 중 하나라도 맞지 않으면 null을 돌려 로그인을 처음부터 다시 하게 한다. */
    private fun decode(value: String): OAuth2AuthorizationRequest? {
        if (value.length > MAX_COOKIE_VALUE_LENGTH) return null
        val parts = value.split(".")
        if (parts.size != 3 || parts[0] != VERSION) return null

        val signature = decodeBase64(parts[2]) ?: return null
        val expected = sign("${parts[0]}.${parts[1]}")
        if (!MessageDigest.isEqual(expected, signature)) return null

        return try {
            val payload = jsonMapper.readTree(decodeBase64(parts[1]) ?: return null)
            if (clock.instant().epochSecond > payload.required("exp").asLong()) return null
            OAuth2AuthorizationRequest
                .authorizationCode()
                .authorizationUri(payload.text("authorizationUri"))
                .clientId(payload.text("clientId"))
                .redirectUri(payload.optionalText("redirectUri"))
                .scopes(payload.required("scopes").map { it.asString() }.toSet())
                .state(payload.optionalText("state"))
                .additionalParameters(payload.textMap("additionalParameters"))
                .attributes(payload.textMap("attributes"))
                .authorizationRequestUri(payload.text("authorizationRequestUri"))
                .build()
        } catch (e: RuntimeException) {
            null
        }
    }

    private fun sign(signingInput: String): ByteArray =
        Mac.getInstance(HMAC_ALGORITHM).run {
            init(signingKey)
            doFinal(signingInput.toByteArray())
        }

    private fun hmac(
        key: ByteArray,
        data: ByteArray,
    ): ByteArray =
        Mac.getInstance(HMAC_ALGORITHM).run {
            init(SecretKeySpec(key, HMAC_ALGORITHM))
            doFinal(data)
        }

    private fun decodeBase64(value: String): ByteArray? =
        try {
            decoder.decode(value)
        } catch (e: IllegalArgumentException) {
            null
        }

    /** 인가 요청의 추가 값(PKCE, nonce, registration_id 등)은 모두 글자다. 글자가 아닌 값은 담지 않는다. */
    private fun stringValues(values: Map<String, Any?>): Map<String, String> =
        values.mapNotNull { (key, value) -> (value as? String)?.let { key to it } }.toMap()

    private fun JsonNode.text(field: String): String = required(field).asString()

    private fun JsonNode.optionalText(field: String): String? = get(field)?.takeUnless { it.isNull }?.asString()

    private fun JsonNode.textMap(field: String): Map<String, Any> =
        required(field).properties().associate { (key, value) -> key to value.asString() }
}
