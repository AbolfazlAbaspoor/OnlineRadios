package com.abolfazl.onlineradios

data class Channel(val name: String, val url: String)

// To add a channel, add one more Channel("name", "url") line here.
val BUILTIN_CHANNELS = listOf(
    Channel("radio faaz", "http://www.radiofaaz.com:8000/radiofaaz"),
    Channel("radio gooshkon", "http://94.182.177.69:8000/live.ogg"),
    Channel("radio gofteman", "http://goftemansara.ir:8000/live.ogg"),
    Channel("radio persian", "http://t.pgbu.ir:8000/live"),
    Channel("radio doniaieh sefid", "http://r.dnst.ir:8000/live")
)
