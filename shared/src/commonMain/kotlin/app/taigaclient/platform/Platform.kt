package app.taigaclient.platform

import io.ktor.client.HttpClient

/** The HTTP engine for this platform: OkHttp on Android, NSURLSession on iOS, java.net.http on the JVM. */
expect fun platformHttpClient(): HttpClient

/** BCP-47 language of the device, sent as `Accept-Language` so Taiga translates status names etc. */
expect fun deviceLanguage(): String?
