package com.example.frontend_android.core

import java.net.URI

object ClientRules {
    fun password(value: String): String? = when {
        value.isBlank() || value.length !in 6..64 -> "密码需为6–64位，不能全部为空白"
        value.toByteArray(Charsets.UTF_8).size > 72 -> "密码UTF-8编码不能超过72字节"
        else -> null
    }

    fun registration(username: String, password: String, nickname: String, confirmation: String): String? = when {
        !Regex("[A-Za-z0-9_]{3,32}").matches(username.trim()) -> "用户名为3–32位字母、数字或下划线"
        nickname.trim().length > 32 -> "昵称不能超过32个字符"
        password != confirmation -> "两次输入的密码不一致"
        else -> password(password)
    }

    fun changePassword(old: String, new: String, confirmation: String): String? = when {
        old.isBlank() || old.toByteArray(Charsets.UTF_8).size > 72 -> "请输入有效的原密码"
        old == new -> "新密码不能与原密码相同"
        new != confirmation -> "两次输入的新密码不一致"
        else -> password(new)
    }

    fun cancellation(password: String, confirmation: String): String? = when {
        password.isBlank() || password.toByteArray(Charsets.UTF_8).size > 72 -> "请输入有效的当前密码（UTF-8不超过72字节）"
        confirmation != "注销" -> "请输入“注销”确认此操作"
        else -> null
    }

    fun server(value: String): String {
        val url = value.trim().trimEnd('/')
        val uri = runCatching { URI(url) }.getOrNull()
        require(uri != null && uri.scheme in listOf("http", "https") && !uri.host.isNullOrBlank()
            && uri.rawUserInfo == null && uri.rawQuery == null && uri.rawFragment == null
            && uri.rawPath.isNullOrEmpty() && (uri.port == -1 || uri.port in 1..65535)) {
            "请输入服务根地址，例如 http://10.0.2.2:8080，不含 /api、账号或查询参数"
        }
        return url
    }
}
