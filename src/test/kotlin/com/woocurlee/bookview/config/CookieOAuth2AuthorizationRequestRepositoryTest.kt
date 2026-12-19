package com.woocurlee.bookview.config

import jakarta.servlet.http.Cookie
import java.io.ByteArrayOutputStream
import java.io.ObjectInputStream
import java.io.ObjectOutputStream
import java.io.Serializable
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.Base64
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.security.config.oauth2.client.CommonOAuth2Provider
import org.springframework.security.oauth2.client.registration.InMemoryClientRegistrationRepository
import org.springframework.security.oauth2.client.web.DefaultOAuth2AuthorizationRequestResolver
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationRequest
import org.springframework.security.oauth2.core.endpoint.OAuth2ParameterNames
import org.springframework.security.oauth2.core.endpoint.PkceParameterNames
import org.springframework.security.oauth2.core.oidc.endpoint.OidcParameterNames

class CookieOAuth2AuthorizationRequestRepositoryTest {
    private val secret = "test-jwt-secret-for-oauth2-cookie-test-only-0123456789"
    private val now = Instant.parse("2026-12-19T00:00:00Z")

    private lateinit var repository: CookieOAuth2AuthorizationRequestRepository

    @BeforeEach
    fun setUp() {
        repository = repositoryAt(now)
        DeserializationCanary.triggered = false
    }

    @Test
    fun `저장한 요청을 다시 읽으면 state, PKCE, 리다이렉트 주소가 그대로다`() {
        val original = resolve("profile", "email")
        assertThat(original.attributes).containsKey(PkceParameterNames.CODE_VERIFIER)
        assertThat(original.additionalParameters).containsKey(PkceParameterNames.CODE_CHALLENGE)

        val loaded = repository.loadAuthorizationRequest(requestWith(save(original)))

        assertSameRequest(loaded, original)
    }

    @Test
    fun `openid 범위를 쓰면 nonce도 그대로 읽힌다`() {
        val original = resolve("openid", "profile", "email")
        assertThat(original.attributes).containsKey(OidcParameterNames.NONCE)
        assertThat(original.additionalParameters).containsKey(OidcParameterNames.NONCE)

        val loaded = repository.loadAuthorizationRequest(requestWith(save(original)))

        assertSameRequest(loaded, original)
    }

    @Test
    fun `쿠키 값은 브라우저 한도 안이고 Java 직렬화 형식이 아니다`() {
        val value = save(resolve("openid", "profile", "email"))

        assertThat(value.length).isLessThan(CookieOAuth2AuthorizationRequestRepository.MAX_COOKIE_VALUE_LENGTH)
        assertThat(value).matches("[A-Za-z0-9_.-]+")
        assertThat(value).doesNotStartWith("rO0")
    }

    @Test
    fun `서명 없는 Java 직렬화 쿠키는 객체로 만들지 않는다`() {
        val forged = javaSerialized(DeserializationCanary())

        val loaded = repository.loadAuthorizationRequest(requestWith(forged))

        assertThat(loaded).isNull()
        assertThat(DeserializationCanary.triggered).describedAs("쿠키 내용으로 객체가 만들어졌다").isFalse()
    }

    @Test
    fun `예전 형식으로 저장된 요청 쿠키는 무시한다`() {
        val legacy = javaSerialized(resolve("profile", "email"))

        assertThat(repository.loadAuthorizationRequest(requestWith(legacy))).isNull()
    }

    @Test
    fun `내용을 바꾼 쿠키는 거절한다`() {
        val value = save(resolve("profile", "email"))
        val (version, payload, signature) = value.split(".")
        val json = String(Base64.getUrlDecoder().decode(payload))
        val tampered = json.replace("https://localhost/login/oauth2/code/google", "https://evil.example/cb")
        assertThat(tampered).isNotEqualTo(json)
        val forged = "$version.${b64(tampered.toByteArray())}.$signature"

        assertThat(repository.loadAuthorizationRequest(requestWith(forged))).isNull()
    }

    @Test
    fun `다른 비밀값으로 서명한 쿠키는 거절한다`() {
        val other =
            CookieOAuth2AuthorizationRequestRepository("another-secret-value-0123456789-abcdef", fixedClock(now))
        val value = saveWith(other, resolve("profile", "email"))

        assertThat(repository.loadAuthorizationRequest(requestWith(value))).isNull()
    }

    @Test
    fun `JWT 비밀값 자체로 서명한 쿠키는 거절한다`() {
        val value = save(resolve("profile", "email"))
        val signingInput = value.substringBeforeLast(".")
        val mac = javax.crypto.Mac.getInstance("HmacSHA256")
        mac.init(javax.crypto.spec.SecretKeySpec(secret.toByteArray(), "HmacSHA256"))
        val forged = "$signingInput.${b64(mac.doFinal(signingInput.toByteArray()))}"

        assertThat(repository.loadAuthorizationRequest(requestWith(forged))).isNull()
    }

    @Test
    fun `잘린 쿠키와 형식이 틀린 쿠키는 거절한다`() {
        val value = save(resolve("profile", "email"))

        listOf(
            value.dropLast(1),
            value.dropLast(10),
            value.substringBeforeLast("."),
            value.substringBefore("."),
            "",
            "v1..",
            "v1.%%%.%%%",
            "v2." + value.substringAfter("."),
            value + ".extra",
        ).forEach {
            assertThat(repository.loadAuthorizationRequest(requestWith(it))).describedAs(it).isNull()
        }
    }

    @Test
    fun `유효 시간이 지난 쿠키는 거절한다`() {
        val value = save(resolve("profile", "email"))
        val expireSeconds = CookieOAuth2AuthorizationRequestRepository.COOKIE_EXPIRE_SECONDS.toLong()

        assertThat(repositoryAt(now.plusSeconds(expireSeconds)).loadAuthorizationRequest(requestWith(value)))
            .isNotNull()
        assertThat(repositoryAt(now.plusSeconds(expireSeconds + 1)).loadAuthorizationRequest(requestWith(value)))
            .isNull()
    }

    @Test
    fun `너무 큰 쿠키는 서명을 계산하기 전에 거절한다`() {
        val huge = "v1." + "A".repeat(CookieOAuth2AuthorizationRequestRepository.MAX_COOKIE_VALUE_LENGTH) + ".AAAA"

        assertThat(repository.loadAuthorizationRequest(requestWith(huge))).isNull()
    }

    @Test
    fun `요청을 꺼내면 쿠키를 지운다`() {
        val value = save(resolve("profile", "email"))
        val response = MockHttpServletResponse()

        val removed = repository.removeAuthorizationRequest(requestWith(value), response)

        assertThat(removed).isNotNull()
        val cleared = response.getCookie(CookieOAuth2AuthorizationRequestRepository.COOKIE_NAME)!!
        assertThat(cleared.maxAge).isZero()
        assertThat(cleared.value).isEmpty()
    }

    private fun assertSameRequest(
        loaded: OAuth2AuthorizationRequest?,
        original: OAuth2AuthorizationRequest,
    ) {
        assertThat(loaded).isNotNull
        loaded!!
        assertThat(loaded.state).isEqualTo(original.state)
        assertThat(loaded.authorizationUri).isEqualTo(original.authorizationUri)
        assertThat(loaded.clientId).isEqualTo(original.clientId)
        assertThat(loaded.redirectUri).isEqualTo(original.redirectUri)
        assertThat(loaded.scopes).isEqualTo(original.scopes)
        assertThat(loaded.grantType).isEqualTo(original.grantType)
        assertThat(loaded.responseType).isEqualTo(original.responseType)
        assertThat(loaded.additionalParameters).isEqualTo(original.additionalParameters)
        assertThat(loaded.attributes).isEqualTo(original.attributes)
        assertThat(loaded.authorizationRequestUri).isEqualTo(original.authorizationRequestUri)
        assertThat(loaded.getAttribute<String>(OAuth2ParameterNames.REGISTRATION_ID)).isEqualTo("google")
    }

    private fun resolve(vararg scopes: String): OAuth2AuthorizationRequest {
        val registration =
            CommonOAuth2Provider.GOOGLE
                .getBuilder("google")
                .clientId("test-client-id")
                .clientSecret("test-client-secret")
                .scope(*scopes)
                .build()
        val resolver =
            DefaultOAuth2AuthorizationRequestResolver(
                InMemoryClientRegistrationRepository(registration),
                "/oauth2/authorization",
            )
        val request =
            MockHttpServletRequest("GET", "/oauth2/authorization/google").apply {
                scheme = "https"
                serverName = "localhost"
                serverPort = 443
                servletPath = "/oauth2/authorization/google"
            }
        return resolver.resolve(request)!!
    }

    private fun save(request: OAuth2AuthorizationRequest): String = saveWith(repository, request)

    private fun saveWith(
        repo: CookieOAuth2AuthorizationRequestRepository,
        request: OAuth2AuthorizationRequest,
    ): String {
        val response = MockHttpServletResponse()
        repo.saveAuthorizationRequest(request, MockHttpServletRequest(), response)
        val cookie = response.getCookie(CookieOAuth2AuthorizationRequestRepository.COOKIE_NAME)!!
        assertThat(cookie.isHttpOnly).isTrue()
        assertThat(cookie.secure).isTrue()
        return cookie.value
    }

    private fun requestWith(value: String) =
        MockHttpServletRequest().apply {
            setCookies(Cookie(CookieOAuth2AuthorizationRequestRepository.COOKIE_NAME, value))
        }

    private fun repositoryAt(instant: Instant) = CookieOAuth2AuthorizationRequestRepository(secret, fixedClock(instant))

    private fun fixedClock(instant: Instant) = Clock.fixed(instant, ZoneOffset.UTC)

    private fun javaSerialized(value: Any): String {
        val bytes =
            ByteArrayOutputStream().use { out ->
                ObjectOutputStream(out).use { it.writeObject(value) }
                out.toByteArray()
            }
        return Base64.getUrlEncoder().encodeToString(bytes)
    }

    private fun b64(bytes: ByteArray) = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
}

/** 쿠키 내용으로 객체가 만들어지는지 확인하는 표시용 클래스. 만들어질 때 표시만 남긴다. */
class DeserializationCanary : Serializable {
    private fun readObject(input: ObjectInputStream) {
        input.defaultReadObject()
        triggered = true
    }

    companion object {
        private const val serialVersionUID = 1L

        @Volatile var triggered = false
    }
}
