package com.musichub.vk

import com.sun.jna.Library
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.ptr.IntByReference
import com.sun.jna.ptr.PointerByReference
import java.util.UUID

internal interface VkKeychain {
    fun put(account: String, value: String)
    fun get(account: String): String
    fun delete(account: String)
}

internal class MacVkSessionVault(private val keychain: VkKeychain = MacKeychain) {
    private var cachedReference: String? = null
    private var cachedToken: String? = null

    @Synchronized
    fun encrypt(token: String): String {
        val account = UUID.randomUUID().toString()
        keychain.put(account, token)
        return "keychain-v1:$account".also { cachedReference = it; cachedToken = token }
    }

    @Synchronized
    fun decrypt(value: String): String {
        if (cachedReference == value) return requireNotNull(cachedToken)
        return keychain.get(account(value)).also { cachedReference = value; cachedToken = it }
    }
    @Synchronized
    fun delete(value: String) {
        keychain.delete(account(value))
        if (cachedReference == value) { cachedReference = null; cachedToken = null }
    }
    private fun account(value: String): String {
        require(value.startsWith("keychain-v1:"))
        val account = value.removePrefix("keychain-v1:")
        require(runCatching { UUID.fromString(account) }.isSuccess)
        return account
    }
}

private object MacKeychain : VkKeychain {
    private interface Security : Library {
        fun SecKeychainAddGenericPassword(keychain: Pointer?, serviceLength: Int, service: ByteArray, accountLength: Int, account: ByteArray, passwordLength: Int, password: ByteArray, item: Pointer?): Int
        fun SecKeychainFindGenericPassword(keychain: Pointer?, serviceLength: Int, service: ByteArray, accountLength: Int, account: ByteArray, passwordLength: IntByReference?, password: PointerByReference?, item: PointerByReference?): Int
        fun SecKeychainItemFreeContent(attributes: Pointer?, data: Pointer): Int
        fun SecKeychainItemDelete(item: Pointer): Int
    }
    private interface CoreFoundation : Library { fun CFRelease(value: Pointer) }

    private val api: Security by lazy { Native.load("/System/Library/Frameworks/Security.framework/Security", Security::class.java) }
    private val core: CoreFoundation by lazy { Native.load("/System/Library/Frameworks/CoreFoundation.framework/CoreFoundation", CoreFoundation::class.java) }
    private val service = "com.vexorter42.unison.vk".toByteArray(Charsets.UTF_8)

    override fun put(account: String, value: String) {
        val accountBytes = account.toByteArray(Charsets.UTF_8)
        val password = value.toByteArray(Charsets.UTF_8)
        try {
            check(api.SecKeychainAddGenericPassword(null, service.size, service, accountBytes.size, accountBytes, password.size, password, null) == 0) { "Не удалось сохранить сессию в Связке ключей" }
        } finally { password.fill(0) }
    }

    override fun get(account: String): String {
        val accountBytes = account.toByteArray(Charsets.UTF_8)
        val length = IntByReference()
        val data = PointerByReference()
        check(api.SecKeychainFindGenericPassword(null, service.size, service, accountBytes.size, accountBytes, length, data, null) == 0) { "Не удалось прочитать сессию из Связки ключей" }
        val pointer = data.value ?: error("Связка ключей вернула пустую сессию")
        try {
            val bytes = pointer.getByteArray(0, length.value)
            return try { bytes.toString(Charsets.UTF_8) } finally { bytes.fill(0) }
        } finally { api.SecKeychainItemFreeContent(null, pointer) }
    }
    override fun delete(account: String) {
        val bytes = account.toByteArray(Charsets.UTF_8)
        val item = PointerByReference()
        val status = api.SecKeychainFindGenericPassword(null, service.size, service, bytes.size, bytes, null, null, item)
        if (status == -25300) return
        check(status == 0) { "Не удалось найти сессию в Связке ключей" }
        val pointer = item.value ?: error("Связка ключей не вернула запись")
        try { check(api.SecKeychainItemDelete(pointer) == 0) { "Не удалось удалить сессию из Связки ключей" } }
        finally { core.CFRelease(pointer) }
    }
}
