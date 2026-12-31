package com.abolfazl.onlineradios

import android.content.Context
import android.content.Intent

/** Links to share the app: always the latest version, or one chosen version. */
object ShareLinks {

    private const val REPO = "https://github.com/AbolfazlAbaspoor/OnlineRadios"

    fun latestUrl(): String = "$REPO/releases/latest"

    fun versionUrl(version: String): String = "$REPO/releases/tag/v$version"

    private fun send(context: Context, text: String) {
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
        val chooser = Intent.createChooser(send, S.t(R.string.sh_share_title))
        if (context !is android.app.Activity) chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            context.startActivity(chooser)
        } catch (e: Exception) {
        }
    }

    /** An invitation that always leads to the newest version. */
    fun shareLatest(context: Context) = send(context, S.t(R.string.sh_invite_latest, latestUrl()))

    fun shareVersion(context: Context, version: String) = send(context, S.t(R.string.sh_invite_version, version, versionUrl(version)))
}
