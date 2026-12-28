package `in`.mihirj.deskmate

import android.Manifest.permission.POST_NOTIFICATIONS
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import androidx.core.content.edit

/** The guard's periodic check, its one notification, and the receivers that keep them alive. */
object Check {
    const val ACTION = "in.mihirj.deskmate.action.CHECK"
    const val INTERVAL_MS = 15 * 60_000L
    const val WAIT_MS = 10_000L
    private const val CHANNEL = "guard"
    private const val ID = 1
    private const val PREFS = "guard"
    private const val MESSAGE = "Android turned Deskmate off. Turn it on again under Accessibility."

    fun schedule(context: Context) {
        val alarm = context.getSystemService(AlarmManager::class.java) ?: return
        val intent = Intent(context, CheckReceiver::class.java).setAction(ACTION)
        val pending = PendingIntent.getBroadcast(
            context, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        alarm.setInexactRepeating(
            AlarmManager.ELAPSED_REALTIME,
            SystemClock.elapsedRealtime() + INTERVAL_MS,
            INTERVAL_MS,
            pending,
        )
    }

    fun accessibilityEnabled(context: Context): Boolean {
        val enabled = Settings.Secure.getInt(context.contentResolver, Settings.Secure.ACCESSIBILITY_ENABLED, 0) == 1
        val services = Settings.Secure.getString(
            context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
        ).orEmpty()
        val component = ComponentName(context, Guard::class.java)
        return enabled && services.split(':').any {
            it.equals(component.flattenToString(), ignoreCase = true) ||
                it.equals(component.flattenToShortString(), ignoreCase = true)
        }
    }

    fun serviceOn(context: Context): Boolean = Guard.running && accessibilityEnabled(context)

    /** True when the alarm started a fresh process and Android has not bound the service yet. */
    fun waitingForBind(context: Context): Boolean {
        Desk.load(context)
        return Desk.state.value.laptops.isNotEmpty() && accessibilityEnabled(context) && !Guard.running
    }

    fun check(context: Context) {
        Desk.load(context)
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (Desk.state.value.laptops.isEmpty() || serviceOn(context)) {
            clear(context)
            return
        }
        if (prefs.getBoolean("notified", false)) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (context.checkSelfPermission(POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, "Deskmate", NotificationManager.IMPORTANCE_DEFAULT),
        )
        val open = PendingIntent.getActivity(
            context, 0, Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = Notification.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Deskmate")
            .setContentText(MESSAGE)
            .setStyle(Notification.BigTextStyle().bigText(MESSAGE))
            .setContentIntent(open)
            .setAutoCancel(true)
            .setOngoing(false)
            .build()
        manager.notify(ID, notification)
        prefs.edit { putBoolean("notified", true) }
    }

    fun clear(context: Context) {
        context.getSystemService(NotificationManager::class.java)?.cancel(ID)
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (prefs.getBoolean("notified", false)) prefs.edit { putBoolean("notified", false) }
    }
}

/** Reschedules the check after a restart or update, and runs it on the alarm. */
class CheckReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val app = context.applicationContext
        if (intent?.action != Check.ACTION) {
            safely("check schedule") { Check.schedule(app) }
            return
        }
        val pending: BroadcastReceiver.PendingResult? = goAsync()
        val run = Runnable {
            safely("check") { Check.check(app) }
            pending?.finish()
        }
        var started = false
        safely("check receiver") {
            if (Check.waitingForBind(app)) {
                Handler(Looper.getMainLooper()).postDelayed(run, Check.WAIT_MS)
            } else {
                run.run()
            }
            started = true
            Check.schedule(app)
        }
        if (!started) pending?.finish()
    }
}
