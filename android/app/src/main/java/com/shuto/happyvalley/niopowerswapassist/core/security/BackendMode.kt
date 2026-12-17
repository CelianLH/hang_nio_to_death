package com.shuto.happyvalley.niopowerswapassist.core.security

/**
 * Exactly one account/data source is active at a time.
 * - EMBEDDED: the app itself logs in to NIO by SMS and talks to NIO directly.
 * - REMOTE: a self-hosted backend owns NIO credentials and exposes its API.
 * - MANUAL: the user pastes an existing NIO token/vehicle/device credential.
 */
enum class BackendMode(val key: String, val title: String) {
    EMBEDDED("embedded", "本机直连"),
    REMOTE("remote", "自托管服务"),
    MANUAL("manual", "手动凭据");

    companion object {
        fun fromKey(raw: String?): BackendMode =
            entries.firstOrNull { it.key == raw } ?: REMOTE
    }
}
