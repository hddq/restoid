package io.github.hddq.restoid.data

import android.app.Activity
import android.app.Service
import android.content.BroadcastReceiver
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.IBinder
import android.provider.Settings
import android.provider.Telephony
import android.telephony.SubscriptionManager
import android.util.Log
import io.github.hddq.restoid.RestoidApplication

/**
 * Minimal components required by Android's [android.app.role.RoleManager.ROLE_SMS]
 * so Restoid can temporarily hold the default SMS role during message restore.
 */
class SmsDeliverReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_DELIVER_ACTION) return
        val messages = Telephony.Sms.Intents.getMessagesFromIntent(intent)
        if (messages.isNullOrEmpty()) return

        val sender = messages.firstOrNull()?.displayOriginatingAddress
            ?: messages.firstOrNull()?.originatingAddress
            ?: return
        val body = buildString {
            for (part in messages) {
                part.messageBody?.let(::append)
            }
        }
        val first = messages.first()
        val values = ContentValues().apply {
            put(Telephony.Sms.ADDRESS, sender)
            put(Telephony.Sms.BODY, body)
            put(Telephony.Sms.DATE, System.currentTimeMillis())
            put(Telephony.Sms.DATE_SENT, first.timestampMillis)
            put(Telephony.Sms.TYPE, Telephony.Sms.MESSAGE_TYPE_INBOX)
            put(Telephony.Sms.READ, 0)
            put(Telephony.Sms.SEEN, 0)
            put(Telephony.Sms.PROTOCOL, first.protocolIdentifier)
            put(Telephony.Sms.REPLY_PATH_PRESENT, if (first.isReplyPathPresent) 1 else 0)
            first.serviceCenterAddress?.let { put(Telephony.Sms.SERVICE_CENTER, it) }
            first.pseudoSubject?.takeIf { it.isNotEmpty() }?.let { put(Telephony.Sms.SUBJECT, it) }
            intent.getIntExtra(SubscriptionManager.EXTRA_SUBSCRIPTION_INDEX, SubscriptionManager.INVALID_SUBSCRIPTION_ID)
                .takeIf { it != SubscriptionManager.INVALID_SUBSCRIPTION_ID }
                ?.let { put(Telephony.Sms.SUBSCRIPTION_ID, it) }
        }
        runCatching {
            context.contentResolver.insert(Telephony.Sms.Inbox.CONTENT_URI, values)
        }.onFailure { e ->
            Log.w(TAG, "Failed to persist incoming SMS while temporarily default SMS app", e)
        }
        try {
            val app = context.applicationContext as? RestoidApplication
            if (app != null && !app.operationRuntimeRepository.state.value.isRunning) {
                val previousLabel = SmsRoleManager(context).getSavedPreviousDefaultSmsAppLabel()
                app.notificationRepository.showDefaultSmsWarningNotification(previousLabel)
            }
        } catch (_: Throwable) {
        }
    }

    private companion object {
        const val TAG = "SmsDeliverReceiver"
    }
}

class MmsWapPushDeliverReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.WAP_PUSH_DELIVER_ACTION) return
        try {
            val app = context.applicationContext as? RestoidApplication
            if (app != null && !app.operationRuntimeRepository.state.value.isRunning) {
                val previousLabel = SmsRoleManager(context).getSavedPreviousDefaultSmsAppLabel()
                app.notificationRepository.showDefaultSmsWarningNotification(previousLabel)
            }
        } catch (_: Throwable) {
        }
    }
}

class SmsComposeStubActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        try {
            startActivity(
                Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            )
        } catch (_: Throwable) {
        }
        finish()
    }
}

class HeadlessSmsSendStubService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        stopSelf(startId)
        return START_NOT_STICKY
    }
}
