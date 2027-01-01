package org.oscar.kb.account

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.core.os.UserManagerCompat
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONException
import org.json.JSONObject
import helium314.keyboard.latin.utils.Log
import java.io.File
import java.io.IOException
import java.security.SecureRandom
import java.util.Base64
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.function.Consumer

/**
 * The optional online extra: an Oscar account whose server improves text. Off until the user turns it on;
 * the keyboard, voice typing included, works without it. Methods that use the network block.
 */
class OscarAccount internal constructor(
    private val file: File,
    private val http: OkHttpClient,
    private val authUrl: String,
    private val webUrl: String,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    sealed class Improved {
        data class Text(val text: String) : Improved()
        /** The text is fine as it is. */
        object Unchanged : Improved()
        object NoCredits : Improved()
        /** The session ended: the user has to sign in again. */
        object SignedOut : Improved()
        object Failed : Improved()
    }

    /** Free credits of this month; [limit] is null when the plan has no limit. */
    data class Usage(val left: Double, val limit: Double?) {
        val dictationsLeft get() = (left / CREDITS_PER_TEXT).toInt()
    }

    private data class State(
        val access: String? = null,
        val refresh: String? = null,
        val expiresAt: Long = 0,
        val email: String? = null,
        val enabled: Boolean = false,
        // the sign-in that was started and not finished yet
        val nonce: String? = null,
        val nonceAt: Long = 0,
    )

    private class Reply(val code: Int, val body: JSONObject?)

    @Volatile private var state = load()
    private val refreshLock = Any()

    val isSignedIn get() = state.refresh != null
    val email get() = state.email
    var isEnabled: Boolean
        get() = state.enabled && isSignedIn
        set(value) = update { it.copy(enabled = value) }

    /** The page to open in the browser. It comes back through [SignInActivity]. */
    fun startSignIn(): String {
        val nonce = ByteArray(16).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
        update { it.copy(nonce = nonce, nonceAt = clock()) }
        return "$authUrl/auth/v1/authorize".toHttpUrl().newBuilder()
            .addQueryParameter("provider", "google")
            .addQueryParameter("redirect_to", "$webUrl/auth/desktop-callback?desktop_state=$nonce")
            .build().toString()
    }

    /**
     * Takes the parameters of the link that ends a sign-in, and turns the extra on. Any app or web page can open such
     * a link, so it only counts when it carries the nonce of a sign-in that was just started here.
     */
    fun finishSignIn(parameter: (String) -> String?): Boolean {
        val current = state
        if (current.nonce == null || parameter("state") != current.nonce || clock() - current.nonceAt > SIGN_IN_MILLIS) return false
        val access = parameter("access_token")
        val refresh = parameter("refresh_token")
        if (access.isNullOrEmpty() || refresh.isNullOrEmpty()) {
            update { it.copy(nonce = null) }
            return false
        }
        val seconds = parameter("expires_in")?.toLongOrNull() ?: 3600
        update { State(access, refresh, clock() + seconds * 1000, emailOf(access), enabled = true) }
        return true
    }

    fun signOut() {
        val access = state.access
        update { State() }
        if (access != null) send(Request.Builder().url("$authUrl/auth/v1/logout?scope=local")
            .header("apikey", PUBLIC_KEY).header("Authorization", "Bearer $access").post(json(JSONObject())))
    }

    /** Wakes the server while the user is still speaking, so that [improve] is quick. */
    fun prepare() {
        if (isEnabled) call(cleanup(JSONObject().put("warmup", true)))
    }

    /** [language] is a language code, or "hi-en" for Hindi in Latin letters. */
    fun improve(text: String, language: String): Improved {
        if (!isEnabled) return Improved.SignedOut
        val reply = call(cleanup(JSONObject()
            .put("text", text)
            .put("mode", "transcribe_cleanup")
            .put("language", language)
            .put("resolveOrgContext", true)))
        if (!isSignedIn) return Improved.SignedOut
        if (reply?.code == 402) return Improved.NoCredits
        if (reply?.code != 200 || reply.body == null) return Improved.Failed
        // The server answers with nothing when it takes the text for noise. The user's words are never dropped here.
        val improved = reply.body.optString("text").trim()
        if (improved.isEmpty() || improved == text.trim()) return Improved.Unchanged
        val start = text.length - text.trimStart().length
        return Improved.Text(text.substring(0, start) + improved + text.substring(text.trimEnd().length))
    }

    /** null when it cannot be found out right now. */
    fun usage(): Usage? {
        val reply = call(Request.Builder().url("$webUrl/api/usage/check?type=stream")) ?: return null
        val body = reply.body
        if ((reply.code != 200 && reply.code != 402) || body == null || !body.has("limit") || !body.has("creditsUsed")) return null
        if (body.isNull("limit")) return Usage(0.0, null)
        val limit = body.optDouble("limit", 0.0)
        return Usage((limit - body.optDouble("creditsUsed", 0.0)).coerceAtLeast(0.0), limit)
    }

    private fun cleanup(body: JSONObject) = Request.Builder().url("$webUrl/api/ai/dictation-cleanup").post(json(body))

    private fun call(request: Request.Builder): Reply? {
        val token = accessToken(null) ?: return null
        val reply = send(request.header("Authorization", "Bearer $token"))
        if (reply?.code != 401) return reply
        val fresh = accessToken(token) ?: return reply
        return send(request.header("Authorization", "Bearer $fresh"))
    }

    /** A token that is still valid and is not [rejected]. Each refresh token works once, so only one thread refreshes. */
    private fun accessToken(rejected: String?): String? = synchronized(refreshLock) {
        val current = state
        val refresh = current.refresh ?: return null
        if (current.access != null && current.access != rejected && current.expiresAt - clock() > 60_000) return current.access
        val reply = send(Request.Builder().url("$authUrl/auth/v1/token?grant_type=refresh_token")
            .header("apikey", PUBLIC_KEY).post(json(JSONObject().put("refresh_token", refresh)))) ?: return null
        val access = reply.body?.optString("access_token").orEmpty()
        val next = reply.body?.optString("refresh_token").orEmpty()
        if (reply.code == 200 && access.isNotEmpty() && next.isNotEmpty()) {
            val expiresAt = clock() + reply.body!!.optLong("expires_in", 3600) * 1000
            // unless the user signed out, or in as someone else, in the meantime
            update { if (it.refresh == refresh) it.copy(access = access, refresh = next, expiresAt = expiresAt) else it }
            return state.access
        }
        if (reply.code in listOf(400, 401, 403) && reply.body != null)
            update { if (it.refresh == refresh) State() else it }
        return null
    }

    private fun send(request: Request.Builder): Reply? = try {
        http.newCall(request.build()).execute().use { response ->
            val text = response.body?.string().orEmpty()
            Reply(response.code, try { JSONObject(text) } catch (e: JSONException) { null })
        }
    } catch (e: IOException) {
        Log.w(TAG, "cannot reach the server: ${e.javaClass.simpleName}")
        null
    }

    private fun json(body: JSONObject) = body.toString().toRequestBody("application/json".toMediaType())

    private fun load(): State = try {
        val saved = JSONObject(file.readText())
        fun text(key: String) = saved.optString(key).ifEmpty { null }
        State(text("access"), text("refresh"), saved.optLong("expiresAt"), text("email"), saved.optBoolean("enabled"),
            text("nonce"), saved.optLong("nonceAt"))
    } catch (e: IOException) {
        State()
    } catch (e: JSONException) {
        State()
    }

    @Synchronized private fun update(change: (State) -> State) {
        val next = change(state)
        state = next
        try {
            val part = File(file.path + ".part")
            part.writeText(JSONObject()
                .put("access", next.access).put("refresh", next.refresh).put("expiresAt", next.expiresAt)
                .put("email", next.email).put("enabled", next.enabled)
                .put("nonce", next.nonce).put("nonceAt", next.nonceAt).toString())
            if (!part.renameTo(file)) throw IOException("cannot rename")
        } catch (e: IOException) {
            Log.w(TAG, "cannot save the account", e)
        }
    }

    companion object {
        private const val TAG = "OscarAccount"
        private const val AUTH_URL = "https://gxioxrtbjwlyhqyvsjxw.supabase.co"
        private const val WEB_URL = "https://oscar.samyarth.org"
        /** Public by design: it only names the project, and is part of every Oscar app. */
        private const val PUBLIC_KEY = "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJpc3MiOiJzdXBhYmFzZSIsInJlZiI6Imd4aW94cnRiandseWhxeXZzanh3Iiwicm9sZSI6ImFub24iLCJpYXQiOjE3Njg0NzA1OTUsImV4cCI6MjA4NDA0NjU5NX0.kqOYYdEhGvPTnqlzDXp1XiFyE9d1HOLwQt33htyM3Lk"
        private const val SIGN_IN_MILLIS = 30 * 60 * 1000L
        private const val CREDITS_PER_TEXT = 0.25

        private val background = Executors.newCachedThreadPool()
        private var instance: OscarAccount? = null

        /** null before the phone is unlocked for the first time after a restart. */
        @JvmStatic @Synchronized fun get(context: Context): OscarAccount? {
            instance?.let { return it }
            if (!UserManagerCompat.isUserUnlocked(context)) return null
            val http = OkHttpClient.Builder().callTimeout(10, TimeUnit.SECONDS).build()
            // not backed up: a session restored on a second phone would end both
            return OscarAccount(File(context.applicationContext.noBackupFilesDir, "oscar_account.json"), http, AUTH_URL, WEB_URL)
                .also { instance = it }
        }

        /** Runs [work] in the background and hands its result to [done] on the main thread. */
        fun <T> inBackground(work: () -> T, done: (T) -> Unit) {
            background.execute {
                val result = work()
                Handler(Looper.getMainLooper()).post { done(result) }
            }
        }

        @JvmStatic fun prepareInBackground(account: OscarAccount) = inBackground({ account.prepare() }, {})

        @JvmStatic fun improveInBackground(account: OscarAccount, text: String, language: String, done: Consumer<Improved>) =
            inBackground({ account.improve(text, language) }, { done.accept(it) })

        /** The keyboard's language as the server knows it. */
        @JvmStatic fun languageOf(locale: Locale) =
            if (locale.language == "hi" && (locale.script == "Latn" || locale.country == "ZZ")) "hi-en" else locale.language

        private fun emailOf(token: String): String? = try {
            JSONObject(String(Base64.getUrlDecoder().decode(token.split(".")[1]))).optString("email").ifEmpty { null }
        } catch (e: RuntimeException) {
            null
        } catch (e: JSONException) {
            null
        }
    }
}
