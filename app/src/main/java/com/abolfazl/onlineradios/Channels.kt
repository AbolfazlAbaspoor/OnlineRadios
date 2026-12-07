package com.abolfazl.onlineradios

data class Channel(val name: String, val url: String)

// Used only until the list has been downloaded for the first time (or if the download never works).
// The real list is managed online, in channels.txt in the GitHub project.
val BUILTIN_CHANNELS = listOf(
    Channel("radio faaz", "http://www.radiofaaz.com:8000/radiofaaz"),
    Channel("radio gooshkon", "http://94.182.177.69:8000/live.ogg")
)
