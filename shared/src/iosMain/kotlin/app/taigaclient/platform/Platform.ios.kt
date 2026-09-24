package app.taigaclient.platform

import io.ktor.client.HttpClient
import io.ktor.client.engine.darwin.Darwin
import platform.Foundation.NSLocale
import platform.Foundation.preferredLanguages

actual fun platformHttpClient(): HttpClient = HttpClient(Darwin)

actual fun deviceLanguage(): String? = NSLocale.preferredLanguages.firstOrNull() as? String
