# JARVIS Phases 4–6: how to add these files

Copy the eight `.kt` files into `app/src/main/java/com/jarvis/wakeword/`. They need no new
libraries. They only rely on `Brain.prefs(context)` and `ChatActivity` from your app.

| File | Phase | What it does |
|---|---|---|
| `Commands.kt` | 4–5 | One entry point: `Commands.handle(context, message)` |
| `PhoneControl.kt` | 4 | Calls, texts, WhatsApp drafts, calendar, navigation, with yes/no confirmation |
| `When.kt` | 4–5 | Understands "tomorrow at 5 pm", "in 20 minutes", "every day at 7" |
| `Schedule.kt` | 5 | Reminders, repeating tasks, morning briefing, alarm receiver |
| `Notify.kt` | 5 | Alerts |
| `MemoryScreen.kt` | 5 | View, search, edit and delete memories |
| `SetupActivity.kt` | 6 | First-time setup for keys and permissions |
| `Backup.kt` | 6 | Backup and restore to a file |

## 1. AndroidManifest.xml

Inside `<manifest>`:

```xml
<uses-permission android:name="android.permission.READ_CONTACTS" />
<uses-permission android:name="android.permission.CALL_PHONE" />
<uses-permission android:name="android.permission.SEND_SMS" />
<uses-permission android:name="android.permission.READ_CALENDAR" />
<uses-permission android:name="android.permission.WRITE_CALENDAR" />
<uses-permission android:name="android.permission.POST_NOTIFICATIONS" />
<uses-permission android:name="android.permission.RECEIVE_BOOT_COMPLETED" />
<uses-permission android:name="android.permission.SCHEDULE_EXACT_ALARM" android:maxSdkVersion="32" />
<uses-permission android:name="android.permission.USE_EXACT_ALARM" />
<uses-permission android:name="android.permission.REQUEST_IGNORE_BATTERY_OPTIMIZATIONS" />
<uses-permission android:name="android.permission.SYSTEM_ALERT_WINDOW" />
<uses-feature android:name="android.hardware.telephony" android:required="false" />

<queries>
    <package android:name="com.google.android.apps.maps" />
    <package android:name="com.whatsapp" />
    <package android:name="com.whatsapp.w4b" />
</queries>
```

Skip any line you already have. Inside `<application>`:

```xml
<activity android:name=".SetupActivity" android:exported="false" />
<receiver android:name=".ScheduleReceiver" android:exported="false">
    <intent-filter>
        <action android:name="android.intent.action.BOOT_COMPLETED" />
        <action android:name="android.intent.action.MY_PACKAGE_REPLACED" />
        <action android:name="android.intent.action.TIME_SET" />
        <action android:name="android.intent.action.TIMEZONE_CHANGED" />
    </intent-filter>
</receiver>
```

## 2. Brain.kt: let commands run before the AI

In the block your diff shows (around line 273), commands are tried first. This is written
against the lines visible in the diff; check that `direct` is what gets spoken when `query`
is null.

```kotlin
val canSearch = !prefs(context).getString("tavily", "").isNullOrBlank()
val command = Commands.handle(context, message)          // new
var query = message.takeIf { command == null && canSearch && needsWeb(it) }   // changed
var direct = command ?: ""                                // changed
val expert = Agents.classify(message)
if (query == null && command == null) {                   // changed
```

`Commands.handle` reads contacts and the calendar, so it must stay on the background thread
this block already runs on.

## 3. ChatActivity.kt

In `onCreate`, before the screen is built:

```kotlin
if (SetupActivity.needed(this)) {
    startActivity(Intent(this, SetupActivity::class.java))
    finish()
    return
}
Schedule.arm(this)
```

In the menu, next to the items from your diff:

```kotlin
item("✎", "Memory", "See and edit what I remember") {
    MemoryScreen.show(this, load = { /* all memories as List<String> */ },
        save = { lines -> /* replace all memories with lines */ })
}
item("⏰", "Reminders", "Scheduled tasks and briefing") {
    val tasks = Schedule.list(this)
    AlertDialog.Builder(this).setTitle("Reminders")
        .setItems(tasks.map { Schedule.describe(it) }.toTypedArray()) { _, i ->
            AlertDialog.Builder(this).setMessage("Delete this?\n\n" + Schedule.describe(tasks[i]))
                .setPositiveButton("Delete") { _, _ -> Schedule.remove(this, tasks[i].id) }
                .setNegativeButton("Keep", null).show()
        }
        .setPositiveButton("Close", null).show()
}
item("⇅", "Backup", "Save or restore everything") { Backup.show(this) }
item("✓", "Setup", "Keys and permissions") { startActivity(Intent(this, SetupActivity::class.java)) }
```

`MemoryScreen` needs two things from your `Memory` class that the diff does not show: a way to
read every memory and a way to replace them all. Put those two calls in `load` and `save`.

And so the file picker result reaches the backup:

```kotlin
override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
    if (Backup.onResult(this, requestCode, resultCode, data)) return
    super.onActivityResult(requestCode, resultCode, data)   // keep your existing code here
}
```

If memories live in a file rather than in `Brain.prefs`, add it to the backup once, e.g. in `onCreate`:

```kotlin
Backup.files = { context -> listOf(File(context.filesDir, "memories.json")) }
```

## 4. WakeWordService.kt: speak reminders aloud

In `onCreate`, using whatever function the service already uses to speak:

```kotlin
Schedule.speak = { text -> main.post { /* your speak function */(text) } }
```

In `onDestroy`: `Schedule.speak = null`. Without this, reminders still arrive as alerts.

Optional weather or news in the briefing:

```kotlin
Briefing.extra = { context -> /* a short AI answer, or null */ }
```

## What you can say

- "Call Rahul", "Call 98765 43210"
- "Text Mum I am running late", "Send a message to Rahul saying see you at five", "WhatsApp Priya that the meeting moved", "Message Amit" (it asks what to say)
- "Schedule a meeting with Priya tomorrow at 3 pm", "What's on my calendar today?"
- "Navigate to Mumbai airport"
- "Remind me to call the bank tomorrow at 10 am", "Remind me every day at 8 pm to take my medicine"
- "Set my morning briefing for 6:30 am", "Turn off the morning briefing", "Brief me"
- "What are my reminders?", "Cancel the reminder about the bank", "Cancel all reminders"

Calls, messages, events and navigation always ask "Say yes or no" first; the question expires after 90 seconds.

## Good to know

- Texts are sent directly when the SMS permission is on; otherwise the draft opens for you to press send. WhatsApp always opens a draft, and the contact's number needs its country code.
- When JARVIS is in the background and "Display over other apps" is off, Android blocks opening the dialer or maps; an alert to tap appears instead.
- Reminders fire on time while idle, but some phone makers (Xiaomi, Oppo, Vivo, Samsung) stop apps unless battery limits are removed; Setup has a button for it.
- Confirmations understand English and a few Hindi words (haan, nahi). Commands are English only.
