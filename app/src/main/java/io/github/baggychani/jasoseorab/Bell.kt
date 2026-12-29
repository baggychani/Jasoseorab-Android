package io.github.baggychani.jasoseorab

import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import io.github.baggychani.jasoseorab.core.Deadline
import io.github.baggychani.jasoseorab.core.Reminder
import io.github.baggychani.jasoseorab.core.remindersOf
import io.github.baggychani.jasoseorab.ui.shortDeadline
import kotlinx.coroutines.launch
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * 마감 알림. 다음에 알릴 때 하나만 핸드폰에 맡겨 두고, 울리면 알린 다음 그다음 것을 맡긴다.
 * 앞날로 잡아 둔 것만 알린다. 이미 지난 때의 알림이 뒤늦게 쏟아지지 않게 한다.
 */
class Bell(private val context: Context, private val desk: Desk) {
    private val prefs = context.getSharedPreferences("bell", Context.MODE_PRIVATE)
    private val board = context.getSystemService(NotificationManager::class.java)
    var on by mutableStateOf(prefs.getBoolean("on", true)); private set
    /** 핸드폰 설정에서 알림이 허락되어 있는지 */
    var allowed by mutableStateOf(board.areNotificationsEnabled()); private set
    var asked by mutableStateOf(prefs.getBoolean("asked", false)); private set
    /** 알림을 눌러서 펼칠 지원서 */
    var opening by mutableStateOf<String?>(null)

    private fun all() = if (on) remindersOf(desk.shelf.projects.filterNot { Samples.owns(it.id) }) else emptyList()
    /** 알릴 마감이 생겼는데 아직 알림을 보내도 되는지 묻지 않았다. */
    fun shouldAsk() = !asked && !allowed && all().any { it.at > LocalDateTime.now() }
    fun nowAsked() { asked = true; prefs.edit { putBoolean("asked", true) } }
    fun look() { allowed = board.areNotificationsEnabled() }
    fun turn(on: Boolean) { this.on = on; prefs.edit { putBoolean("on", on) }; tick() }

    fun tick(now: LocalDateTime = LocalDateTime.now()) {
        if (!desk.ready) return
        look()
        val all = all().filter { Deadline.isUpcoming(it.deadline, now) }
        val planned = prefs.getStringSet("planned", null).orEmpty()
        for (note in board.activeNotifications) if (all.none { it.projectId == note.tag }) board.cancel(note.tag, note.id)
        for (r in all) if (r.key in planned && r.at <= now && r.at.toLocalDate() == now.toLocalDate()) show(r)
        val next = all.filter { it.at > now }
        prefs.edit(commit = true) { putStringSet("planned", next.mapTo(HashSet(), Reminder::key)) }
        val ring = PendingIntent.getBroadcast(context, 0, Intent(context, BellReceiver::class.java).setAction(BellReceiver.DUE),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val alarms = context.getSystemService(AlarmManager::class.java)
        val at = next.minOfOrNull { it.at }
        if (at == null) alarms.cancel(ring) else alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(), ring)
    }

    @SuppressLint("MissingPermission")
    private fun show(r: Reminder) {
        board.createNotificationChannel(NotificationChannel("due", "마감 알림", NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(context, r.projectId.hashCode(), Intent(context, MainActivity::class.java).putExtra(OPEN, r.projectId).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val whenIs = when (r.daysLeft) { 0 -> "오늘"; 1 -> "내일"; else -> "${r.daysLeft}일 뒤" }
        board.notify(r.projectId, 1, Notification.Builder(context, "due").setSmallIcon(R.drawable.ic_bell).setColor(0xFF2E469E.toInt())
            .setContentTitle("${r.name}, $whenIs 마감이에요").setContentText("${shortDeadline(r.deadline)}까지").setContentIntent(open).setAutoCancel(true).build())
    }

    companion object { const val OPEN = "project" }
}

/** 알릴 때가 되었거나, 핸드폰이 다시 켜졌거나, 시각이 바뀌었거나, 새 버전이 설치되었다. */
class BellReceiver : BroadcastReceiver() {
    companion object { const val DUE = "io.github.baggychani.jasoseorab.DUE" }
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            DUE, Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED -> Unit
            else -> return
        }
        val app = context.applicationContext as JasoseorabApp
        val done = goAsync()
        app.scope.launch { try { app.opened.join(); app.bell.tick() } finally { done.finish() } }
    }
}
