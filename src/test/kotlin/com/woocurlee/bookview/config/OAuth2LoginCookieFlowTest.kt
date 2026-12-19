package com.woocurlee.bookview.config

import jakarta.servlet.http.Cookie
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.test.web.servlet.setup.DefaultMockMvcBuilder
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import org.springframework.web.context.WebApplicationContext
import org.springframework.web.util.UriComponentsBuilder

/** 로그인 시작과 콜백이 인가 요청 쿠키를 거쳐 이어지는지 확인한다. (구글로 요청을 보내기 전 단계까지만) */
@SpringBootTest
class OAuth2LoginCookieFlowTest {
    @Autowired lateinit var context: WebApplicationContext

    @Autowired lateinit var repository: CookieOAuth2AuthorizationRequestRepository

    private lateinit var mockMvc: MockMvc

    @BeforeEach
    fun setUp() {
        mockMvc =
            MockMvcBuilders
                .webAppContextSetup(context)
                .apply<DefaultMockMvcBuilder>(springSecurity())
                .build()
    }

    @Test
    fun `로그인을 시작하면 구글로 보낸 state와 PKCE 값이 쿠키에 담긴다`() {
        val result =
            mockMvc
                .perform(get("/oauth2/authorization/google"))
                .andExpect(status().is3xxRedirection)
                .andReturn()
        val location = UriComponentsBuilder.fromUriString(result.response.redirectedUrl!!).build()
        val cookie = result.response.getCookie(CookieOAuth2AuthorizationRequestRepository.COOKIE_NAME)!!

        val saved =
            repository.loadAuthorizationRequest(MockHttpServletRequest().apply { setCookies(cookie) })!!

        assertThat(location.host).isEqualTo("accounts.google.com")
        assertThat(location.queryParams.getFirst("state")).isNotBlank()
        assertThat(saved.state).isEqualTo(decode(location.queryParams.getFirst("state")))
        assertThat(saved.additionalParameters["code_challenge"])
            .isEqualTo(location.queryParams.getFirst("code_challenge"))
        assertThat(saved.attributes["code_verifier"]).isNotNull()
    }

    @Test
    fun `조작된 쿠키로 콜백하면 토큰을 요청하지 않고 로그인 실패로 보낸다`() {
        mockMvc
            .perform(
                get("/login/oauth2/code/google")
                    .param("code", "c")
                    .param("state", "s")
                    .cookie(Cookie(CookieOAuth2AuthorizationRequestRepository.COOKIE_NAME, "v1.e30.AAAA")),
            ).andExpect(status().is3xxRedirection)
            .andExpect(redirectedUrl("/login-error"))
    }

    @Test
    fun `state가 다른 콜백은 토큰을 요청하지 않고 로그인 실패로 보낸다`() {
        val cookie =
            mockMvc
                .perform(get("/oauth2/authorization/google"))
                .andReturn()
                .response
                .getCookie(CookieOAuth2AuthorizationRequestRepository.COOKIE_NAME)!!

        mockMvc
            .perform(
                get("/login/oauth2/code/google")
                    .param("code", "c")
                    .param("state", "different-state")
                    .cookie(cookie),
            ).andExpect(status().is3xxRedirection)
            .andExpect(redirectedUrl("/login-error"))
    }

    private fun decode(value: String?) = java.net.URLDecoder.decode(value, Charsets.UTF_8)
}
