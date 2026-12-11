package com.musichub.vk

import com.sun.jna.platform.win32.Crypt32Util
import java.util.Base64

internal object VkTestConfig {
    val secret: String get() = System.getenv("UNISON_VK_TEST_CLIENT_SECRET").orEmpty()
    val enabled: Boolean get() = secret.isNotBlank() && System.getProperty("os.name").startsWith("Windows", ignoreCase = true)
    fun encrypt(token: String): String = "dpapi-v1:" + Base64.getEncoder().encodeToString(Crypt32Util.cryptProtectData(token.toByteArray(Charsets.UTF_8)))
    fun decrypt(value: String): String {
        require(value.startsWith("dpapi-v1:")) { "Не удалось прочитать сессию ВК" }
        return Crypt32Util.cryptUnprotectData(Base64.getDecoder().decode(value.removePrefix("dpapi-v1:"))).toString(Charsets.UTF_8)
    }
}
