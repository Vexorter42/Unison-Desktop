package com.musichub.search

internal fun searchErrorMessage(source: String, error: Throwable): String {
    val message = error.message.orEmpty()
    if (source == "YouTube" && message.contains("Got HTML document, expected JSON response", ignoreCase = true)) {
        return "YouTube: сервис вернул неожиданную страницу. Проверьте подключение или VPN и попробуйте позже."
    }
    val detail = message.ifBlank { "не удалось выполнить поиск" }
    return if (detail.startsWith("$source:", ignoreCase = true)) detail else "$source: $detail"
}
