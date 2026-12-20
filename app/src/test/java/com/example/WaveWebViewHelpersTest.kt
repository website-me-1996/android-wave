package com.example

import com.example.ui.components.WaveWebUrls
import com.example.ui.components.WaveWebViewHelpers
import com.example.ui.components.WaveWebViewState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WaveWebViewHelpersTest {

    @Test
    fun `sanitizeUrl preserves valid http and https links and blocks unsafe schemes`() {
        assertEquals(WaveWebUrls.FACEBOOK_HOME, WaveWebViewHelpers.sanitizeUrl(""))
        assertEquals("https://m.facebook.com/login", WaveWebViewHelpers.sanitizeUrl("m.facebook.com/login"))
        assertEquals("https://mbasic.facebook.com/", WaveWebViewHelpers.sanitizeUrl("https://mbasic.facebook.com/"))
        assertEquals(WaveWebUrls.FACEBOOK_HOME, WaveWebViewHelpers.sanitizeUrl("javascript:alert(1)"))
        assertEquals(WaveWebUrls.FACEBOOK_HOME, WaveWebViewHelpers.sanitizeUrl("file:///etc/passwd"))
        assertEquals(WaveWebUrls.FACEBOOK_HOME, WaveWebViewHelpers.sanitizeUrl("data:text/html,hi"))
    }

    @Test
    fun `extractExplicitScheme detects explicit URI schemes without tripping on host ports`() {
        assertEquals("https", WaveWebViewHelpers.extractExplicitScheme("https://m.facebook.com/"))
        assertEquals("http", WaveWebViewHelpers.extractExplicitScheme("http://example.com"))
        assertEquals("fb", WaveWebViewHelpers.extractExplicitScheme("fb://feed"))
        assertEquals("intent", WaveWebViewHelpers.extractExplicitScheme("intent://scan/#Intent;end"))
        assertEquals("market", WaveWebViewHelpers.extractExplicitScheme("market://details?id=com.facebook.katana"))
        assertEquals("javascript", WaveWebViewHelpers.extractExplicitScheme("javascript:alert(1)"))
        assertEquals("file", WaveWebViewHelpers.extractExplicitScheme("file:///etc/hosts"))
        assertEquals("data", WaveWebViewHelpers.extractExplicitScheme("data:text/html,hi"))
        assertNull(WaveWebViewHelpers.extractExplicitScheme("m.facebook.com/login"))
        assertNull(WaveWebViewHelpers.extractExplicitScheme("example.com:8080/path"))
    }

    @Test
    fun `deriveCleanMobileUserAgent strips wv and Version markers for reliable Facebook login`() {
        val rawWebViewUa =
            "Mozilla/5.0 (Linux; Android 14; SM-A346E Build/UP1A.231005.007; wv) AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/130.0.6723.58 Mobile Safari/537.36"
        val cleaned = WaveWebViewHelpers.deriveCleanMobileUserAgent(rawWebViewUa)

        assertFalse("Cleaned UA must not contain '; wv'", cleaned.contains("; wv"))
        assertFalse("Cleaned UA must not contain 'Version/4.0'", cleaned.contains("Version/4.0"))
        assertTrue("Cleaned UA must keep Chrome/ token", cleaned.contains("Chrome/130.0.6723.58"))
        assertTrue("Cleaned UA must keep Mobile token", cleaned.contains("Mobile"))

        assertEquals(
            WaveWebViewHelpers.FALLBACK_MOBILE_CHROME_UA,
            WaveWebViewHelpers.deriveCleanMobileUserAgent(null)
        )
        assertEquals(
            WaveWebViewHelpers.FALLBACK_MOBILE_CHROME_UA,
            WaveWebViewHelpers.deriveCleanMobileUserAgent("CustomNonChromeAgent/1.0")
        )
    }

    @Test
    fun `hasFacebookSessionCookie detects c_user accurately`() {
        assertTrue(WaveWebViewHelpers.hasFacebookSessionCookie("datr=abc; sb=xyz; c_user=100012345678; xs=token"))
        assertTrue(WaveWebViewHelpers.hasFacebookSessionCookie("c_user=9999"))
        assertFalse(WaveWebViewHelpers.hasFacebookSessionCookie("datr=abc; sb=xyz; fr=123"))
        assertFalse(WaveWebViewHelpers.hasFacebookSessionCookie("c_user=; xs=123"))
        assertFalse(WaveWebViewHelpers.hasFacebookSessionCookie(null))
        assertFalse(WaveWebViewHelpers.hasFacebookSessionCookie(""))
    }

    @Test
    fun `isAllowedWebScheme accepts only http and https`() {
        assertTrue(WaveWebViewHelpers.isAllowedWebScheme("https"))
        assertTrue(WaveWebViewHelpers.isAllowedWebScheme("HTTP"))
        assertFalse(WaveWebViewHelpers.isAllowedWebScheme("fb"))
        assertFalse(WaveWebViewHelpers.isAllowedWebScheme("intent"))
        assertFalse(WaveWebViewHelpers.isAllowedWebScheme("javascript"))
        assertFalse(WaveWebViewHelpers.isAllowedWebScheme(null))
    }

    @Test
    fun `WaveWebViewState navigateTo silently blocks unsafe schemes and custom rejected URLs while keeping currentUrl`() {
        val state = WaveWebViewState(WaveWebUrls.FACEBOOK_HOME)

        // Valid navigation updates currentUrl
        assertTrue(state.navigateTo("m.facebook.com/notifications.php"))
        assertEquals("https://m.facebook.com/notifications.php", state.currentUrl)

        // Unsafe / external app schemes are silently blocked without changing currentUrl
        assertFalse(state.navigateTo("fb://profile/123"))
        assertFalse(state.navigateTo("market://details?id=com.facebook.katana"))
        assertFalse(state.navigateTo("javascript:alert(1)"))
        assertFalse(state.navigateTo("file:///etc/passwd"))
        assertEquals("https://m.facebook.com/notifications.php", state.currentUrl)

        // Custom URL filter silently blocks rejected URLs and keeps currentUrl intact
        state.setRawUrlFilter { url -> url.contains("facebook.com") }
        assertFalse(state.navigateTo("https://ads.tracker.example/promo"))
        assertEquals("https://m.facebook.com/notifications.php", state.currentUrl)

        assertTrue(state.navigateTo("https://mbasic.facebook.com/login/"))
        assertEquals("https://mbasic.facebook.com/login/", state.currentUrl)
    }

    @Test
    fun `WaveWebViewState clearSession resets login state and navigates back to login page`() {
        val state = WaveWebViewState(WaveWebUrls.FACEBOOK_HOME)
        state.isLoggedIn = true
        var callbackInvoked = false

        state.clearSession {
            callbackInvoked = true
        }

        assertFalse(state.isLoggedIn)
        assertEquals(WaveWebUrls.FACEBOOK_LOGIN, state.currentUrl)
        assertTrue(callbackInvoked)
    }

    @Test
    fun `WaveWebViewState readability mode toggles cleanly`() {
        val state = WaveWebViewState(WaveWebUrls.FACEBOOK_HOME)
        assertFalse(state.isReadabilityModeEnabled)

        state.toggleReadabilityMode()
        assertTrue(state.isReadabilityModeEnabled)

        state.setReadabilityMode(false)
        assertFalse(state.isReadabilityModeEnabled)
    }
}

