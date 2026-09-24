package app.taigaclient.platform

import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import java.util.Locale

actual fun platformHttpClient(): HttpClient = HttpClient(OkHttp)

actual fun deviceLanguage(): String? = Locale.getDefault().toLanguageTag()
