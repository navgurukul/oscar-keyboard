package org.oscar.kb

import android.net.Uri
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okhttp3.mockwebserver.SocketPolicy
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.oscar.kb.account.OscarAccount
import org.oscar.kb.account.OscarAccount.Improved
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.util.Base64
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList

@RunWith(RobolectricTestRunner::class)
class OscarAccountTest {
    @get:Rule val folder = TemporaryFolder()
    private val server = MockWebServer()
    private val requests = CopyOnWriteArrayList<RecordedRequest>()
    private var answer: (RecordedRequest) -> MockResponse = { MockResponse().setResponseCode(500) }
    private var time = 1_000_000L
    private lateinit var file: File
    private lateinit var account: OscarAccount

    @Before fun setUp() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest) = answer(request).also { requests.add(request) }
        }
        server.start()
        file = File(folder.root, "account.json")
        account = open()
    }

    @After fun tearDown() = server.shutdown()

    @Test fun `is off and silent until the user signs in`() {
        assertFalse(account.isSignedIn)
        assertFalse(account.isEnabled)
        account.isEnabled = true
        assertFalse(account.isEnabled)
        account.prepare()
        assertEquals(Improved.SignedOut, account.improve("hello", "en"))
        assertNull(account.usage())
        assertEquals(0, requests.size)
    }

    @Test fun `sign-in only counts when it was started here`() {
        assertFalse(finish("anything"))
        val nonce = startSignIn()
        assertFalse(finish("wrong"))
        assertFalse(account.finishSignIn { null })
        assertTrue(finish(nonce))
        assertTrue(account.isEnabled)
        assertEquals("a@example.org", account.email)
        assertFalse("works once", finish(nonce))

        account = OscarAccount(File(folder.root, "other.json"), OkHttpClient(), url(), url()) { time }
        val late = startSignIn()
        time += 31 * 60 * 1000
        assertFalse(finish(late))
    }

    @Test fun `stays signed in and on or off after a restart`() {
        signIn()
        assertTrue(open().isEnabled)
        account.isEnabled = false
        assertTrue(open().isSignedIn)
        assertFalse(open().isEnabled)
        assertEquals(Improved.SignedOut, account.improve("hello", "en"))
        assertEquals(0, requests.size)
    }

    @Test fun `improves the text and keeps the spaces around it`() {
        signIn()
        answer = { ok("""{"text":"Hello, world."}""") }
        assertEquals(Improved.Text(" Hello, world. "), account.improve(" hello world ", "en"))
        val request = requests.single()
        assertEquals("/api/ai/dictation-cleanup", request.path)
        assertEquals("Bearer " + token(1), request.getHeader("Authorization"))
        val body = JSONObject(request.body.readUtf8())
        assertEquals("en", body.getString("language"))
        assertEquals("transcribe_cleanup", body.getString("mode"))
    }

    @Test fun `never loses the user's words`() {
        signIn()
        answer = { ok("""{"text":""}""") }
        assertEquals(Improved.Unchanged, account.improve("hello ", "en"))
        answer = { ok("""{"text":"hello"}""") }
        assertEquals(Improved.Unchanged, account.improve("hello ", "en"))
        answer = { MockResponse().setResponseCode(500) }
        assertEquals(Improved.Failed, account.improve("hello ", "en"))
        answer = { ok("<html>Wi-Fi login</html>") }
        assertEquals(Improved.Failed, account.improve("hello ", "en"))
        answer = { MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AT_START) }
        assertEquals(Improved.Failed, account.improve("hello ", "en"))
        answer = { ok("""{"error":"Not enough credits"}""").setResponseCode(402) }
        assertEquals(Improved.NoCredits, account.improve("hello ", "en"))
        assertTrue(account.isSignedIn)
    }

    @Test fun `renews the session when it is old or refused`() {
        signIn()
        answer = { if (it.path!!.startsWith("/auth/v1/token")) session(2) else ok("""{"text":"Hi."}""") }
        time += 3600 * 1000
        assertEquals(Improved.Text("Hi."), account.improve("hi", "en"))
        assertEquals(listOf("/auth/v1/token?grant_type=refresh_token", "/api/ai/dictation-cleanup"), requests.map { it.path })
        assertEquals("refresh1", JSONObject(requests[0].body.readUtf8()).getString("refresh_token"))
        assertEquals("Bearer " + token(2), requests[1].getHeader("Authorization"))

        requests.clear()
        answer = {
            if (it.path!!.startsWith("/auth/v1/token")) session(3)
            else if (it.getHeader("Authorization") == "Bearer " + token(2)) MockResponse().setResponseCode(401)
            else ok("""{"text":"Hi."}""")
        }
        assertEquals(Improved.Text("Hi."), account.improve("hi", "en"))
        assertEquals("refresh2", JSONObject(requests[1].body.readUtf8()).getString("refresh_token"))
        assertEquals(3, requests.size)
    }

    @Test fun `signs out when the session has ended, not when the server is down`() {
        signIn()
        time += 3600 * 1000
        answer = { MockResponse().setResponseCode(503) }
        assertEquals(Improved.Failed, account.improve("hi", "en"))
        assertTrue(account.isSignedIn)
        answer = { ok("""{"error_code":"refresh_token_not_found"}""").setResponseCode(400) }
        assertEquals(Improved.SignedOut, account.improve("hi", "en"))
        assertFalse(open().isSignedIn)
    }

    @Test fun `shows what is left`() {
        signIn()
        answer = { ok("""{"canRecord":true,"creditsUsed":6.5,"creditsRemaining":18.5,"limit":25}""") }
        val usage = account.usage()!!
        assertEquals(18.5, usage.left, 0.0)
        assertEquals(25.0, usage.limit!!, 0.0)
        assertEquals(74, usage.dictationsLeft)
        assertEquals("/api/usage/check?type=stream", requests.single().path)
        answer = { ok("""{"error":"Not enough credits","creditsUsed":25,"creditsRemaining":0,"limit":25}""").setResponseCode(402) }
        assertEquals(0, account.usage()!!.dictationsLeft)
        answer = { ok("""{"creditsUsed":0,"creditsRemaining":null,"limit":null}""") }
        assertNull(account.usage()!!.limit)
        answer = { MockResponse().setResponseCode(500) }
        assertNull(account.usage())
    }

    @Test fun `signing out forgets everything`() {
        signIn()
        answer = { MockResponse().setResponseCode(204) }
        account.signOut()
        assertEquals("/auth/v1/logout?scope=local", requests.single().path)
        assertFalse(open().isSignedIn)
        assertFalse(file.readText().contains("refresh1"))
    }

    @Test fun `a Hinglish keyboard gets Latin letters`() {
        assertEquals("hi-en", OscarAccount.languageOf(Locale.forLanguageTag("hi-Latn")))
        assertEquals("hi-en", OscarAccount.languageOf(Locale("hi", "ZZ")))
        assertEquals("hi", OscarAccount.languageOf(Locale("hi")))
        assertEquals("en", OscarAccount.languageOf(Locale.UK))
    }

    private fun url() = server.url("/").toString().trimEnd('/')
    private fun open() = OscarAccount(file, OkHttpClient(), url(), url()) { time }

    /** Starts a sign-in as the settings screen does, and returns its nonce. */
    private fun startSignIn(): String {
        val page = Uri.parse(account.startSignIn())
        assertEquals("/auth/v1/authorize", page.path)
        assertEquals("google", page.getQueryParameter("provider"))
        val back = Uri.parse(page.getQueryParameter("redirect_to"))
        assertEquals("/auth/desktop-callback", back.path)
        return back.getQueryParameter("desktop_state")!!
    }

    private fun finish(nonce: String): Boolean {
        val link = Uri.parse("oscar://auth/callback?success=true&access_token=${token(1)}&refresh_token=refresh1&expires_in=3600&state=$nonce")
        return account.finishSignIn(link::getQueryParameter)
    }

    private fun signIn() = assertTrue(finish(startSignIn()))

    private fun token(n: Int) =
        "x." + Base64.getUrlEncoder().withoutPadding().encodeToString("""{"email":"a@example.org","n":$n}""".toByteArray()) + ".x"

    private fun ok(body: String) = MockResponse().setBody(body)
    private fun session(n: Int) = ok("""{"access_token":"${token(n)}","refresh_token":"refresh$n","expires_in":3600}""")
}
