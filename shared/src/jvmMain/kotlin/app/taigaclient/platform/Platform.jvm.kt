package app.taigaclient.platform

import io.ktor.client.HttpClient
import io.ktor.client.engine.java.Java
import java.util.Locale

actual fun platformHttpClient(): HttpClient = HttpClient(Java)

actual fun deviceLanguage(): String? = Locale.getDefault().toLanguageTag()
