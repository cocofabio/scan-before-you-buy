package com.scanbeforeyoubuy

internal fun fixture(path: String): String {
    val loader = checkNotNull(Thread.currentThread().contextClassLoader)
    val stream = checkNotNull(loader.getResourceAsStream(path)) {
        "Missing fixture $path"
    }
    return stream.bufferedReader().use { it.readText() }
}
