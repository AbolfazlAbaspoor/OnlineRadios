package com.abolfazl.onlineradios

import android.content.Context
import org.json.JSONObject

/**
 * Holds the GitHub tokens (encrypted by the Android Keystore) and renews them.
 * The access token lasts 8 hours. The refresh token is used to get a new one, and GitHub replaces
 * the refresh token every time (rotation), so the new pair is saved straight away.
 * All functions here may use the network, so call them from a background thread.
 */
object CloudAuth {

    private const val KEY_TOKENS = "tokens"

    @Synchronized
    fun load(context: Context): GitHubApi.Tokens? {
        val text = SecureStore.get(context, KEY_TOKENS) ?: return null
        return try {
            val o = JSONObject(text)
            GitHubApi.Tokens(
                o.getString("access"),
                o.optString("refresh", "").ifEmpty { null },
                o.getLong("accessExp"),
                o.getLong("refreshExp")
            )
        } catch (e: Exception) {
            null
        }
    }

    @Synchronized
    fun save(context: Context, tokens: GitHubApi.Tokens) {
        val o = JSONObject()
            .put("access", tokens.access)
            .put("refresh", tokens.refresh ?: "")
            .put("accessExp", tokens.accessExpiresAt)
            .put("refreshExp", tokens.refreshExpiresAt)
        SecureStore.put(context, KEY_TOKENS, o.toString())
    }

    @Synchronized
    fun clear(context: Context) {
        SecureStore.remove(context, KEY_TOKENS)
    }

    fun isSignedIn(context: Context): Boolean = load(context) != null

    /** A token that is valid now. Renews it first if it is about to expire. */
    @Synchronized
    fun accessToken(context: Context): String {
        val tokens = load(context) ?: throw GitHubApi.ApiException(401, "You are not signed in")
        if (System.currentTimeMillis() < tokens.accessExpiresAt - 60_000L) return tokens.access
        return renewLocked(context, tokens).access
    }

    /** "Renew token": gets a brand new token pair now. */
    @Synchronized
    fun renew(context: Context) {
        val tokens = load(context) ?: throw GitHubApi.ApiException(401, "You are not signed in")
        renewLocked(context, tokens)
    }

    private fun renewLocked(context: Context, tokens: GitHubApi.Tokens): GitHubApi.Tokens {
        val refresh = tokens.refresh
            ?: throw GitHubApi.ApiException(401, "This sign-in cannot be renewed. Sign in again.")
        if (System.currentTimeMillis() > tokens.refreshExpiresAt) {
            clear(context)
            throw GitHubApi.ApiException(401, "Your sign-in has expired. Sign in again.")
        }
        try {
            val fresh = GitHubApi.refresh(CloudConfig.clientId(context), refresh)
            save(context, fresh)
            return fresh
        } catch (e: GitHubApi.ApiException) {
            if (e.code == 401) {
                // GitHub said the refresh token is dead, so the user has to sign in again.
                clear(context)
                throw GitHubApi.ApiException(401, "Your sign-in is no longer valid. Sign in again.")
            }
            // A temporary problem (server error, rate limit): keep the tokens and try later.
            throw e
        }
        // A network error (IOException) passes through and keeps the tokens for a later try.
    }
}
