package com.abolfazl.onlineradios

import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * The few GitHub requests the app needs: sign in (device flow), renew the token, and read and write
 * ONE private gist that holds the encrypted backup. Nothing here prints or logs a token.
 */
object GitHubApi {

    class ApiException(val code: Int, message: String) : Exception(message)

    class DeviceCode(
        val deviceCode: String,
        val userCode: String,
        val verificationUri: String,
        val expiresIn: Int,
        val interval: Int
    )

    class Tokens(
        val access: String,
        val refresh: String?,
        val accessExpiresAt: Long,
        val refreshExpiresAt: Long
    )

    sealed class Poll {
        class Done(val tokens: Tokens) : Poll()
        object Pending : Poll()
        class SlowDown(val interval: Int) : Poll()
        class Failed(val message: String) : Poll()
    }

    class User(val id: Long, val login: String)

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .build()

    private val json = "application/json; charset=utf-8".toMediaType()

    private fun send(request: Request): Pair<Int, String> {
        val response = client.newCall(request).execute()
        return response.use { Pair(it.code, it.body?.string().orEmpty()) }
    }

    private fun errorText(body: String, code: Int): String =
        try {
            val o = JSONObject(body)
            o.optString("error_description").ifEmpty { o.optString("message") }
                .ifEmpty { o.optString("error") }
                .ifEmpty { "GitHub answered with code $code" }
        } catch (e: Exception) {
            "GitHub answered with code $code"
        }

    private fun postForm(url: String, fields: Map<String, String>): Pair<Int, String> {
        val form = FormBody.Builder()
        for ((k, v) in fields) form.add(k, v)
        return send(
            Request.Builder().url(url)
                .header("Accept", "application/json")
                .header("User-Agent", "OnlineRadios")
                .post(form.build())
                .build()
        )
    }

    private fun api(token: String, path: String): Request.Builder =
        Request.Builder().url("https://api.github.com$path")
            .header("Authorization", "Bearer $token")
            .header("Accept", "application/vnd.github+json")
            .header("X-GitHub-Api-Version", "2022-11-28")
            .header("User-Agent", "OnlineRadios")

    // ------------------------------------------------------------ Sign in

    fun requestDeviceCode(clientId: String): DeviceCode {
        val (code, body) = postForm("https://github.com/login/device/code", mapOf("client_id" to clientId))
        val o = JSONObject(body)
        if (code != 200 || !o.has("device_code")) throw ApiException(code, errorText(body, code))
        return DeviceCode(
            o.getString("device_code"),
            o.getString("user_code"),
            o.optString("verification_uri", "https://github.com/login/device"),
            o.optInt("expires_in", 900),
            o.optInt("interval", 5)
        )
    }

    private fun tokensFrom(o: JSONObject): Tokens {
        val now = System.currentTimeMillis()
        val expiresIn = o.optLong("expires_in", 0L)
        val refreshIn = o.optLong("refresh_token_expires_in", 0L)
        return Tokens(
            o.getString("access_token"),
            o.optString("refresh_token", "").ifEmpty { null },
            if (expiresIn > 0) now + expiresIn * 1000 else Long.MAX_VALUE,
            if (refreshIn > 0) now + refreshIn * 1000 else Long.MAX_VALUE
        )
    }

    fun pollToken(clientId: String, deviceCode: String): Poll {
        val (code, body) = postForm(
            "https://github.com/login/oauth/access_token",
            mapOf(
                "client_id" to clientId,
                "device_code" to deviceCode,
                "grant_type" to "urn:ietf:params:oauth:grant-type:device_code"
            )
        )
        val o = try {
            JSONObject(body)
        } catch (e: Exception) {
            return Poll.Failed("GitHub answered with code $code")
        }
        if (o.has("access_token")) return Poll.Done(tokensFrom(o))
        return when (o.optString("error")) {
            "authorization_pending" -> Poll.Pending
            "slow_down" -> Poll.SlowDown(o.optInt("interval", 10))
            "expired_token" -> Poll.Failed("The code expired. Start the sign-in again.")
            "access_denied" -> Poll.Failed("The sign-in was cancelled on GitHub.")
            "device_flow_disabled" ->
                Poll.Failed("Device sign-in is not switched on for this app's GitHub App. The owner must enable it.")
            else -> Poll.Failed(errorText(body, code))
        }
    }

    /**
     * Swaps the refresh token for a new access token AND a new refresh token (GitHub rotates it:
     * the old pair stops working). A token made by the device flow needs no client secret.
     */
    fun refresh(clientId: String, refreshToken: String): Tokens {
        val (code, body) = postForm(
            "https://github.com/login/oauth/access_token",
            mapOf("client_id" to clientId, "grant_type" to "refresh_token", "refresh_token" to refreshToken)
        )
        // Server trouble or a rate limit says nothing about the token: it must be kept and tried again later.
        if (code >= 500 || code == 429) throw ApiException(code, "GitHub is busy right now (code $code)")
        val o = try {
            JSONObject(body)
        } catch (e: Exception) {
            throw ApiException(if (code in 200..299) 502 else code, "GitHub answered with code $code")
        }
        if (!o.has("access_token")) {
            val error = o.optString("error")
            // Only these answers mean the refresh token itself is dead.
            val dead = error in setOf("bad_refresh_token", "invalid_grant", "unauthorized_client", "incorrect_client_credentials")
            if (dead) throw ApiException(401, errorText(body, code))
            throw ApiException(if (code == 403) 429 else 503, "GitHub could not renew the sign-in now (" + error.ifEmpty { "code $code" } + ")")
        }
        return tokensFrom(o)
    }

    fun user(token: String): User {
        val (code, body) = send(api(token, "/user").get().build())
        if (code != 200) throw ApiException(code, errorText(body, code))
        val o = JSONObject(body)
        return User(o.getLong("id"), o.optString("login"))
    }

    // ------------------------------------------------------------ Radio suggestions (owner only)

    private const val REPO_API = "/repos/AbolfazlAbaspoor/OnlineRadios"

    class Suggestion(
        val number: Int,
        val author: String,
        val name: String,
        val link: String,
        val language: String,
        val category: String
    )

    private fun field(body: String, label: String): String {
        val m = Regex("###\\s*" + Regex.escape(label) + "\\s*\\n+(.*?)(?=\\n###|\\z)", RegexOption.DOT_MATCHES_ALL).find(body)
        val value = m?.groupValues?.get(1)?.trim()?.replace(Regex("\\s+"), " ").orEmpty()
        return if (value == "_No response_") "" else value
    }

    /** The open radio suggestions. Reading needs no special permission. */
    fun listSuggestions(token: String): List<Suggestion> {
        val (code, body) = send(api(token, "$REPO_API/issues?state=open&per_page=100").get().build())
        if (code != 200) throw ApiException(code, errorText(body, code))
        val array = JSONArray(body)
        val list = ArrayList<Suggestion>()
        for (i in 0 until array.length()) {
            val issue = array.getJSONObject(i)
            if (issue.has("pull_request")) continue
            // People without write access cannot set labels, so a suggestion is told by its title.
            if (!issue.optString("title").startsWith("Radio suggestion")) continue
            val text = issue.optString("body")
            list.add(
                Suggestion(
                    issue.getInt("number"),
                    issue.optJSONObject("user")?.optString("login").orEmpty(),
                    field(text, "Radio name"), field(text, "Stream link"),
                    field(text, "Language"), field(text, "Category")
                )
            )
        }
        return list
    }

    /** Sends a suggestion as a new issue, in the same form as the web form. */
    fun createSuggestion(token: String, name: String, link: String, language: String, category: String): Int {
        val text = "### Radio name\n\n$name\n\n### Stream link\n\n$link\n\n### Language\n\n" +
            language.ifEmpty { "_No response_" } + "\n\n### Category\n\n" + category.ifEmpty { "_No response_" }
        val body = JSONObject().put("title", "Radio suggestion: $name").put("body", text).toString().toRequestBody(json)
        val (code, answer) = send(api(token, "$REPO_API/issues").post(body).build())
        if (code != 201) throw ApiException(code, errorText(answer, code))
        return JSONObject(answer).optInt("number")
    }

    /** Puts the label "approved" on the suggestion. The workflow add-radio.yml then adds it to channels.txt. */
    fun approveSuggestion(token: String, number: Int) {
        val body = JSONObject().put("labels", JSONArray().put("approved")).toString().toRequestBody(json)
        val (code, text) = send(api(token, "$REPO_API/issues/$number/labels").post(body).build())
        if (code != 200 && code != 201) throw ApiException(code, errorText(text, code))
    }

    /** Closes the suggestion without adding it. */
    fun rejectSuggestion(token: String, number: Int) {
        val comment = JSONObject().put("body", "Thank you for the suggestion. It was not added.").toString().toRequestBody(json)
        send(api(token, "$REPO_API/issues/$number/comments").post(comment).build())
        val body = JSONObject().put("state", "closed").toString().toRequestBody(json)
        val (code, text) = send(api(token, "$REPO_API/issues/$number").patch(body).build())
        if (code != 200) throw ApiException(code, errorText(text, code))
    }

    // ------------------------------------------------------------ The backup gist

    /** Looks for the backup among the signed-in user's own gists. Returns its id, or null. */
    fun findBackupGist(token: String): String? {
        for (page in 1..3) {
            val (code, body) = send(api(token, "/gists?per_page=100&page=$page").get().build())
            if (code != 200) throw ApiException(code, errorText(body, code))
            val array = JSONArray(body)
            if (array.length() == 0) return null
            for (i in 0 until array.length()) {
                val gist = array.getJSONObject(i)
                val files = gist.optJSONObject("files") ?: continue
                if (gist.optString("description") == CloudConfig.GIST_DESCRIPTION && files.has(CloudConfig.FILE_NAME)) {
                    return gist.getString("id")
                }
            }
        }
        return null
    }

    /** The encrypted text of the backup, or null when that gist does not exist (any more). */
    fun readBackup(token: String, gistId: String): String? {
        val (code, body) = send(api(token, "/gists/$gistId").get().build())
        if (code == 404) return null
        if (code != 200) throw ApiException(code, errorText(body, code))
        val file = JSONObject(body).optJSONObject("files")?.optJSONObject(CloudConfig.FILE_NAME) ?: return null
        if (file.optBoolean("truncated", false)) {
            val (c2, raw) = send(
                Request.Builder().url(file.getString("raw_url")).header("User-Agent", "OnlineRadios").get().build()
            )
            if (c2 != 200) throw ApiException(c2, "GitHub answered with code $c2")
            return raw
        }
        return file.optString("content")
    }

    private fun backupBody(content: String, create: Boolean): String {
        val files = JSONObject().put(CloudConfig.FILE_NAME, JSONObject().put("content", content))
        val o = JSONObject().put("description", CloudConfig.GIST_DESCRIPTION).put("files", files)
        if (create) o.put("public", false)
        return o.toString()
    }

    /** Makes a new SECRET gist and returns its id. */
    fun createBackup(token: String, content: String): String {
        val (code, body) = send(
            api(token, "/gists").post(backupBody(content, true).toRequestBody(json)).build()
        )
        if (code != 201) throw ApiException(code, errorText(body, code))
        return JSONObject(body).getString("id")
    }

    /** Returns false when the gist is gone (404), so the caller can make a new one. */
    fun updateBackup(token: String, gistId: String, content: String): Boolean {
        val (code, body) = send(
            api(token, "/gists/$gistId").patch(backupBody(content, false).toRequestBody(json)).build()
        )
        if (code == 404) return false
        if (code != 200) throw ApiException(code, errorText(body, code))
        return true
    }

    fun deleteBackup(token: String, gistId: String) {
        val (code, body) = send(api(token, "/gists/$gistId").delete().build())
        if (code != 204 && code != 404) throw ApiException(code, errorText(body, code))
    }
}
