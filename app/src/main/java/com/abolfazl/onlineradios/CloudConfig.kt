package com.abolfazl.onlineradios

import android.content.Context

/** Fixed names for the cloud backup. The client id of the GitHub App is public and is set by the owner. */
object CloudConfig {
    const val GIST_DESCRIPTION = "Online Radios backup (encrypted)"
    const val FILE_NAME = "online-radios-backup.json"

    /** The Client ID of the owner's GitHub App (res/values/cloud_config.xml). It is not a secret. */
    fun clientId(context: Context): String = context.getString(R.string.github_client_id).trim()

    fun isConfigured(context: Context): Boolean = clientId(context).isNotEmpty()
}
