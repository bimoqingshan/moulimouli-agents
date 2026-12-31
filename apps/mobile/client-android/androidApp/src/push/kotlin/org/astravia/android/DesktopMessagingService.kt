package org.astravia.android

import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.coroutines.suspendCoroutine
import org.astravia.android.app.AppContainer
import org.astravia.android.app.SessionNotifier

internal fun installPush(container: AppContainer, allowed: () -> Boolean) {
    container.installPush(allowed) {
        suspendCoroutine { continuation ->
            FirebaseMessaging.getInstance().token.addOnCompleteListener { task ->
                if (task.isSuccessful) continuation.resume(task.result)
                else continuation.resumeWithException(task.exception ?: IllegalStateException())
            }
        }
    }
}

class DesktopMessagingService : FirebaseMessagingService() {
    override fun onMessageReceived(message: RemoteMessage) {
        SessionNotifier.receive(applicationContext, message.data)
    }

    override fun onNewToken(token: String) {
        SessionNotifier.rotated(applicationContext, token)
    }
}
