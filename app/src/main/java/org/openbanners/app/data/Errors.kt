package org.openbanners.app.data

import org.openbanners.app.i18n.t
import java.io.IOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

/**
 * A message for the screen. Network failures get plain words instead of the
 * exception text ("Unable to resolve host …"); server errors keep their own message.
 */
fun friendlyError(e: Throwable, fallback: String? = null): String? {
    val cause = generateSequence(e) { it.cause }.firstOrNull { it !is ApiException && it is IOException } ?: e
    return when {
        e is ApiException -> e.message?.takeIf { it.isNotBlank() } ?: fallback
        cause is UnknownHostException || cause is ConnectException || cause is NoRouteToHostException ->
            t("You're offline. Check your connection and try again.")
        cause is SocketTimeoutException -> t("Bannergress is taking too long to answer. Try again in a moment.")
        cause is SSLException -> t("Couldn't make a secure connection. Check your connection and try again.")
        cause is IOException -> fallback ?: t("Something went wrong with the connection. Try again.")
        else -> e.message?.takeIf { it.isNotBlank() } ?: fallback
    }
}
