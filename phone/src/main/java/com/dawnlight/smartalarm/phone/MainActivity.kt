package com.dawnlight.smartalarm.phone

import android.Manifest
import android.app.NotificationManager
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.format.DateFormat
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimeInput
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.dawnlight.smartalarm.alarm.AlarmMath
import com.dawnlight.smartalarm.data.Alarm
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

private val WINDOWS = listOf(0, 10, 15, 20, 30, 45)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Keeps the status bar icons readable in both light and dark themes.
        enableEdgeToEdge()
        setContent {
            MaterialTheme(colorScheme = if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()) { App() }
        }
    }

    override fun onResume() {
        super.onResume()
        Alarms.refresh(this)
    }
}

@Composable
private fun App() {
    var editing by remember { mutableStateOf<Alarm?>(null) }
    val context = LocalContext.current
    val data by PhoneStore.get(context).data.collectAsState()
    val current = editing
    Scaffold(
        floatingActionButton = {
            if (current == null) {
                ExtendedFloatingActionButton(onClick = { editing = Alarm(id = 0, hour = 7, minute = 0) }) { Text("+ Alarm") }
            }
        },
    ) { padding ->
        val modifier = Modifier.padding(padding)
        if (current == null) {
            AlarmList(data, modifier) { editing = it }
        } else {
            BackHandler { editing = null }
            Editor(current, data, modifier) { editing = null }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AlarmList(data: PhoneData, modifier: Modifier, onEdit: (Alarm) -> Unit) {
    val context = LocalContext.current
    val now = System.currentTimeMillis()
    LazyColumn(modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { Text("Dawnlight", style = MaterialTheme.typography.headlineLarge, modifier = Modifier.padding(top = 16.dp)) }
        item { StatusCard(data) }
        item { Permissions() }
        items(data.alarms, key = { it.id }) { alarm ->
            val on = AlarmMath.nextOccurrence(alarm.copy(handledUntil = 0L), now) != null
            Card(onClick = { onEdit(alarm) }, modifier = Modifier.fillMaxWidth()) {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(clock(alarm.hour, alarm.minute), style = MaterialTheme.typography.displaySmall)
                        Text(listOf(alarm.label, days(alarm), window(alarm.windowMinutes)).filter { it.isNotBlank() }.joinToString(" · "))
                    }
                    Switch(on, onCheckedChange = { checked ->
                        Alarms.save(context, alarm.copy(enabled = checked), data.windowOverrides[alarm.id])
                    })
                }
            }
        }
        item {
            Text("Default smart wake window", style = MaterialTheme.typography.titleMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                WINDOWS.forEach { w ->
                    FilterChip(data.defaultWindow == w, { Alarms.setDefaultWindow(context, w) }, label = { Text(window(w)) })
                }
            }
        }
        item {
            OutlinedButton(
                onClick = {
                    val t = LocalTime.now().plusMinutes(3)
                    Alarms.save(context, Alarm(id = 0, hour = t.hour, minute = t.minute, label = "Test"), 0)
                },
                modifier = Modifier.fillMaxWidth().padding(bottom = 96.dp),
            ) { Text("Test: ring the watch in about 3 minutes") }
        }
    }
}

@Composable
private fun StatusCard(data: PhoneData) {
    val backup = Backup.next(data)
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Text(
                if (data.synced) "On your watch ✓" else "Not on your watch yet",
                style = MaterialTheme.typography.titleMedium,
                color = if (data.synced) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
            )
            if (!data.synced) Text("Open Dawnlight on the watch. Until it confirms, this phone rings at the set time.")
            backup?.let {
                val at = Instant.ofEpochMilli(it.at).atZone(ZoneId.systemDefault())
                Text("Phone backup: ${at.format(DateTimeFormatter.ofPattern("EEE "))}${clock(at.hour, at.minute)}")
            }
            data.watch.problems.forEach { Text(it, color = MaterialTheme.colorScheme.error) }
        }
    }
}

@Composable
private fun Permissions() {
    val context = LocalContext.current
    var refresh by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) {
        refresh++
        onPauseOrDispose { }
    }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { refresh++ }
    val nm = context.getSystemService(NotificationManager::class.java)
    @Suppress("UNUSED_EXPRESSION") refresh // re-read permission state when this changes
    if (!nm.areNotificationsEnabled()) {
        Button({ launcher.launch(Manifest.permission.POST_NOTIFICATIONS) }, Modifier.fillMaxWidth()) {
            Text("Allow notifications (needed for the backup alarm)")
        }
    } else if (Build.VERSION.SDK_INT >= 34 && !nm.canUseFullScreenIntent()) {
        Button(
            {
                context.startActivity(
                    Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, "package:${context.packageName}".toUri()),
                )
            },
            Modifier.fillMaxWidth(),
        ) { Text("Allow full-screen alarms") }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun Editor(alarm: Alarm, data: PhoneData, modifier: Modifier, onDone: () -> Unit) {
    val context = LocalContext.current
    val time = rememberTimePickerState(alarm.hour, alarm.minute, DateFormat.is24HourFormat(context))
    var label by remember { mutableStateOf(alarm.label) }
    var days by remember { mutableStateOf(alarm.days) }
    var window by remember { mutableStateOf(data.windowOverrides[alarm.id]) }
    var vibrate by remember { mutableStateOf(alarm.vibrate) }
    var sound by remember { mutableStateOf(alarm.sound) }

    Column(
        modifier.padding(16.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        TimeInput(time, Modifier.align(Alignment.CenterHorizontally))
        OutlinedTextField(label, { label = it }, label = { Text("Label") }, modifier = Modifier.fillMaxWidth())
        Text("Repeat (none = once)")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DayOfWeek.entries.forEach { d ->
                FilterChip(
                    d.value in days,
                    { days = if (d.value in days) days - d.value else days + d.value },
                    label = { Text(d.getDisplayName(TextStyle.SHORT, Locale.getDefault())) },
                )
            }
        }
        Text("Smart wake (wakes you at or before the set time)")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(window == null, { window = null }, label = { Text("Default (${window(data.defaultWindow)})") })
            WINDOWS.forEach { w -> FilterChip(window == w, { window = w }, label = { Text(window(w)) }) }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Watch vibration", Modifier.weight(1f))
            Switch(vibrate, { vibrate = it })
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Watch sound", Modifier.weight(1f))
            Switch(sound, { sound = it })
        }
        Button(
            {
                Alarms.save(
                    context,
                    alarm.copy(
                        hour = time.hour, minute = time.minute, label = label.trim(), days = days,
                        vibrate = vibrate, sound = sound, enabled = true,
                    ),
                    window,
                )
                onDone()
            },
            Modifier.fillMaxWidth(),
        ) { Text("Save") }
        if (alarm.id != 0) {
            TextButton({ Alarms.delete(context, alarm.id); onDone() }, Modifier.fillMaxWidth()) { Text("Delete") }
        }
        TextButton(onDone, Modifier.fillMaxWidth()) { Text("Cancel") }
    }
}

@Composable
private fun clock(hour: Int, minute: Int): String {
    val pattern = if (DateFormat.is24HourFormat(LocalContext.current)) "HH:mm" else "h:mm a"
    return LocalTime.of(hour, minute).format(DateTimeFormatter.ofPattern(pattern))
}

private fun days(alarm: Alarm): String =
    if (alarm.days.isEmpty()) "Once"
    else alarm.days.sorted().joinToString(" ") { DayOfWeek.of(it).getDisplayName(TextStyle.SHORT, Locale.getDefault()) }

private fun window(minutes: Int) = if (minutes == 0) "Exact" else "$minutes min"
