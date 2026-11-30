package com.jarvis.automation

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.jarvis.core.database.RoutineDao
import com.jarvis.core.database.RoutineEntity
import com.jarvis.core.database.RoutineRunEntity
import com.jarvis.core.model.ActionStatus
import com.jarvis.core.model.FocusSessionState
import com.jarvis.core.model.PlanStepStatus
import com.jarvis.core.model.RoutineActionStep
import com.jarvis.core.model.RoutineDefinition
import com.jarvis.core.model.RoutineRunRecord
import com.jarvis.core.model.RoutineTriggerType
import com.jarvis.core.model.TaskPlan
import com.jarvis.core.model.TaskPlanStep
import com.jarvis.core.model.ToolExecutionRequest
import com.jarvis.device.DeviceToolExecutor
import com.jarvis.device.RuntimeServiceHooks
import com.jarvis.device.ToolRegistry
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.Calendar
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put

@Singleton
class AutomationRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val routineDao: RoutineDao,
    private val deviceToolExecutor: DeviceToolExecutor,
    private val contextEngine: ContextEngine,
    private val json: Json
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _focusState = MutableStateFlow(FocusSessionState())
    val focusState: StateFlow<FocusSessionState> = _focusState.asStateFlow()

    private val _activeTaskPlan = MutableStateFlow<TaskPlan?>(null)
    val activeTaskPlan: StateFlow<TaskPlan?> = _activeTaskPlan.asStateFlow()

    private var focusTimerJob: Job? = null

    init {
        RuntimeServiceHooks.focusStarter = { mins, label ->
            startFocusSession(mins, label, enableDnd = true, targetPackage = null)
            "Focus session '$label' started for $mins minutes."
        }
        RuntimeServiceHooks.emergencyStopHandler = {
            stopFocusSession()
            cancelActivePlan()
        }
        scope.launch {
            seedDefaultRoutinesIfEmpty()
        }
    }

    fun observeRoutines(): Flow<List<RoutineDefinition>> = routineDao.observeRoutines().map { list ->
        list.map { it.toDomain() }
    }

    fun observeRuns(): Flow<List<RoutineRunRecord>> = routineDao.observeRuns().map { list ->
        list.map {
            RoutineRunRecord(
                id = it.id,
                routineId = it.routineId,
                routineName = it.routineName,
                status = runCatching { ActionStatus.valueOf(it.status) }.getOrDefault(ActionStatus.COMPLETED),
                summary = it.summary,
                startedAtMs = it.startedAtMs,
                finishedAtMs = it.finishedAtMs
            )
        }
    }

    suspend fun saveRoutine(def: RoutineDefinition) {
        routineDao.upsertRoutine(def.toEntity())
        if (def.enabled && def.triggerType == RoutineTriggerType.SCHEDULED_DAILY) {
            schedulePeriodicCheck()
        }
    }

    suspend fun setEnabled(id: String, enabled: Boolean) = routineDao.setEnabled(id, enabled)

    suspend fun deleteRoutine(id: String) = routineDao.deleteRoutine(id)

    suspend fun exportRoutinesJson(): String {
        val current = routineDao.getEnabledRoutines().map { it.toDomain() }
        return json.encodeToString(current)
    }

    suspend fun importRoutinesJson(raw: String): Result<Int> = runCatching {
        val parsed = json.decodeFromString<List<RoutineDefinition>>(raw)
        parsed.forEach { routineDao.upsertRoutine(it.copy(id = UUID.randomUUID().toString()).toEntity()) }
        parsed.size
    }

    /**
     * Teach Mode compiler: turns natural language e.g.
     * "focus mode = DND + study app + 50-minute timer" into a validated RoutineDefinition.
     */
    fun compileTeachModeRoutine(name: String, instruction: String): RoutineDefinition {
        val lower = instruction.lowercase()
        val clauses = lower.split(Regex("""\s*(?:\+|,| and then | then | and )\s*""")).filter { it.isNotBlank() }
        val steps = mutableListOf<RoutineActionStep>()
        var order = 0

        clauses.forEach { clause ->
            when {
                clause.contains("dnd") || clause.contains("do not disturb") -> {
                    steps += RoutineActionStep(
                        order++,
                        "set_dnd",
                        buildJsonObject { put("enabled", !clause.contains("off")) }.toString(),
                        "Enable Do Not Disturb"
                    )
                }
                clause.contains("timer") -> {
                    val mins = Regex("""(\d+)""").find(clause)?.groupValues?.get(1)?.toIntOrNull() ?: 25
                    val secs = if (clause.contains("sec")) mins else mins * 60
                    steps += RoutineActionStep(
                        order++,
                        "set_timer",
                        buildJsonObject { put("seconds", secs); put("label", name) }.toString(),
                        "Start $mins-minute timer"
                    )
                }
                clause.contains("flashlight") || clause.contains("torch") -> {
                    steps += RoutineActionStep(
                        order++,
                        "toggle_flashlight",
                        buildJsonObject { put("enabled", !clause.contains("off")) }.toString(),
                        "Toggle flashlight"
                    )
                }
                clause.contains("notification") -> {
                    steps += RoutineActionStep(order++, "read_notifications", "{}", "Summarize important notifications")
                }
                clause.contains("battery") || clause.contains("status") -> {
                    steps += RoutineActionStep(order++, "get_device_status", "{}", "Check device status")
                }
                clause.contains("focus") -> {
                    val mins = Regex("""(\d+)""").find(clause)?.groupValues?.get(1)?.toIntOrNull() ?: 50
                    steps += RoutineActionStep(
                        order++,
                        "start_focus_session",
                        buildJsonObject { put("minutes", mins); put("label", name) }.toString(),
                        "Start $mins-minute Focus Guardian"
                    )
                }
                clause.contains("app") || clause.startsWith("open ") -> {
                    val target = clause.removePrefix("open ").replace(" app", "").trim().ifBlank { "Notes" }
                    steps += RoutineActionStep(
                        order++,
                        "open_app",
                        buildJsonObject { put("app_name", target) }.toString(),
                        "Open $target"
                    )
                }
            }
        }

        if (steps.isEmpty()) {
            steps += RoutineActionStep(0, "get_device_status", "{}", "Check device readiness")
        }

        return RoutineDefinition(
            id = UUID.randomUUID().toString(),
            name = name.ifBlank { "Custom Teach Routine" },
            description = instruction,
            triggerPhrase = name.lowercase(),
            triggerType = RoutineTriggerType.MANUAL_OR_VOICE,
            steps = steps
        )
    }

    suspend fun runRoutine(routineId: String): RoutineRunRecord {
        val routine = routineDao.getRoutine(routineId)?.toDomain()
            ?: return RoutineRunRecord(
                UUID.randomUUID().toString(),
                routineId,
                "Missing Routine",
                ActionStatus.FAILED,
                "Routine not found.",
                System.currentTimeMillis(),
                System.currentTimeMillis()
            )
        val started = System.currentTimeMillis()

        // Evaluate conditions
        val snap = contextEngine.capture(includeWeatherFetch = false)
        val minBattery = routine.conditionBatteryMin
        if (minBattery != null && snap.batteryPercent < minBattery) {
            val skipped = RoutineRunRecord(
                UUID.randomUUID().toString(),
                routine.id,
                routine.name,
                ActionStatus.CANCELLED,
                "Skipped: battery ${snap.batteryPercent}% is below minimum $minBattery%.",
                started,
                System.currentTimeMillis()
            )
            routineDao.insertRun(skipped.toEntity())
            return skipped
        }
        if (routine.conditionWifiRequired && !isWifiConnected()) {
            val skipped = RoutineRunRecord(
                UUID.randomUUID().toString(),
                routine.id,
                routine.name,
                ActionStatus.CANCELLED,
                "Skipped: Wi-Fi condition not met.",
                started,
                System.currentTimeMillis()
            )
            routineDao.insertRun(skipped.toEntity())
            return skipped
        }

        val plan = TaskPlan(
            id = UUID.randomUUID().toString(),
            objective = routine.name,
            steps = routine.steps.sortedBy { it.order }.mapIndexed { idx, s ->
                val contract = ToolRegistry.find(s.toolId)
                TaskPlanStep(
                    index = idx,
                    toolId = s.toolId,
                    title = s.humanLabel,
                    argumentsJson = s.argumentsJson,
                    riskLevel = contract?.riskLevel ?: com.jarvis.core.model.RiskLevel.PERSONAL,
                    reversible = contract?.reversible == true
                )
            }
        )

        val finalPlan = executePlan(plan)
        val completedCount = finalPlan.steps.count { it.status == PlanStepStatus.COMPLETED }
        val overallStatus = when {
            finalPlan.steps.any { it.status == PlanStepStatus.FAILED } && completedCount == 0 -> ActionStatus.FAILED
            finalPlan.steps.any { it.status == PlanStepStatus.NEEDS_CONFIRMATION || it.status == PlanStepStatus.NEEDS_USER_ACTION } -> ActionStatus.NEEDS_USER_ACTION
            else -> ActionStatus.COMPLETED
        }

        val summary = finalPlan.steps.joinToString(" | ") { "${it.title}: ${it.resultSummary}" }
        val record = RoutineRunRecord(
            id = UUID.randomUUID().toString(),
            routineId = routine.id,
            routineName = routine.name,
            status = overallStatus,
            summary = summary,
            startedAtMs = started,
            finishedAtMs = System.currentTimeMillis()
        )
        routineDao.insertRun(record.toEntity())
        routineDao.upsertRoutine(routine.copy(lastRunAtMs = record.finishedAtMs).toEntity())
        return record
    }

    /**
     * Multi-step orchestrator: validates each step, checks permissions, executes sequentially,
     * halts cleanly on Risk-3 confirmation or cancellation, and records verification outcomes.
     */
    suspend fun executePlan(initialPlan: TaskPlan): TaskPlan {
        _activeTaskPlan.value = initialPlan
        val updatedSteps = initialPlan.steps.toMutableList()

        for (i in updatedSteps.indices) {
            val currentPlan = _activeTaskPlan.value ?: break
            if (currentPlan.isCancelled) {
                updatedSteps[i] = updatedSteps[i].copy(status = PlanStepStatus.CANCELLED, resultSummary = "Cancelled by user")
                continue
            }
            while (_activeTaskPlan.value?.isPaused == true && _activeTaskPlan.value?.isCancelled == false) {
                delay(200)
            }

            val step = updatedSteps[i]
            updatedSteps[i] = step.copy(status = PlanStepStatus.RUNNING)
            _activeTaskPlan.update { it?.copy(steps = updatedSteps.toList()) }

            val argsObj = runCatching { json.parseToJsonElement(step.argumentsJson).jsonObject }.getOrElse { JsonObject(emptyMap()) }
            val result = deviceToolExecutor.execute(
                ToolExecutionRequest(
                    callId = UUID.randomUUID().toString(),
                    toolId = step.toolId,
                    arguments = argsObj,
                    sourcePrompt = initialPlan.objective
                )
            )

            val mappedStatus = when (result.status) {
                ActionStatus.COMPLETED, ActionStatus.INITIATED -> PlanStepStatus.COMPLETED
                ActionStatus.NEEDS_CONFIRMATION -> PlanStepStatus.NEEDS_CONFIRMATION
                ActionStatus.NEEDS_USER_ACTION -> PlanStepStatus.NEEDS_USER_ACTION
                ActionStatus.CANCELLED -> PlanStepStatus.CANCELLED
                ActionStatus.FAILED, ActionStatus.UNVERIFIED -> PlanStepStatus.FAILED
            }
            updatedSteps[i] = step.copy(
                status = mappedStatus,
                resultSummary = result.summary,
                verificationNote = result.verificationNote,
                undoHint = result.undoHint
            )
            _activeTaskPlan.update { it?.copy(steps = updatedSteps.toList()) }

            if (mappedStatus == PlanStepStatus.NEEDS_CONFIRMATION) break
        }

        val finalPlan = _activeTaskPlan.value?.copy(steps = updatedSteps.toList()) ?: initialPlan.copy(steps = updatedSteps)
        _activeTaskPlan.value = finalPlan
        return finalPlan
    }

    fun pauseActivePlan() = _activeTaskPlan.update { it?.copy(isPaused = true) }
    fun resumeActivePlan() = _activeTaskPlan.update { it?.copy(isPaused = false) }
    fun cancelActivePlan() = _activeTaskPlan.update { it?.copy(isCancelled = true) }

    fun startFocusSession(minutes: Int, label: String, enableDnd: Boolean, targetPackage: String?) {
        focusTimerJob?.cancel()
        val totalSecs = minutes.coerceIn(1, 240) * 60
        _focusState.value = FocusSessionState(
            active = true,
            label = label,
            durationMinutes = minutes,
            remainingSeconds = totalSecs,
            dndEnabled = enableDnd,
            targetAppPackage = targetPackage,
            startedAtMs = System.currentTimeMillis()
        )
        if (enableDnd) {
            scope.launch {
                deviceToolExecutor.execute(
                    ToolExecutionRequest(
                        callId = UUID.randomUUID().toString(),
                        toolId = "set_dnd",
                        arguments = buildJsonObject { put("enabled", true) }
                    )
                )
            }
        }
        focusTimerJob = scope.launch {
            while (_focusState.value.active && _focusState.value.remainingSeconds > 0) {
                delay(1000)
                _focusState.update { s ->
                    val next = (s.remainingSeconds - 1).coerceAtLeast(0)
                    s.copy(remainingSeconds = next, active = next > 0)
                }
            }
            if (enableDnd) {
                deviceToolExecutor.execute(
                    ToolExecutionRequest(
                        callId = UUID.randomUUID().toString(),
                        toolId = "set_dnd",
                        arguments = buildJsonObject { put("enabled", false) }
                    )
                )
            }
        }
    }

    fun stopFocusSession() {
        focusTimerJob?.cancel()
        val wasDnd = _focusState.value.dndEnabled
        _focusState.value = FocusSessionState(active = false)
        if (wasDnd) {
            scope.launch {
                deviceToolExecutor.execute(
                    ToolExecutionRequest(
                        callId = UUID.randomUUID().toString(),
                        toolId = "set_dnd",
                        arguments = buildJsonObject { put("enabled", false) }
                    )
                )
            }
        }
    }

    private fun schedulePeriodicCheck() {
        val work = PeriodicWorkRequestBuilder<ScheduledRoutineWorker>(15, TimeUnit.MINUTES).build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            "jarvis_scheduled_routines",
            ExistingPeriodicWorkPolicy.KEEP,
            work
        )
    }

    private fun isWifiConnected(): Boolean {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return false
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
    }

    private suspend fun seedDefaultRoutinesIfEmpty() {
        if (routineDao.getEnabledRoutines().isNotEmpty()) return
        val defaults = listOf(
            RoutineDefinition(
                id = "preset_focus_mode",
                name = "Deep Focus Session",
                description = "Enable Focus Guardian for 50 minutes and turn on Do Not Disturb.",
                triggerPhrase = "start focus routine",
                triggerType = RoutineTriggerType.FOCUS_START,
                steps = listOf(
                    RoutineActionStep(0, "start_focus_session", buildJsonObject { put("minutes", 50); put("label", "Deep Focus") }.toString(), "Start 50m Focus Guardian")
                )
            ),
            RoutineDefinition(
                id = "preset_morning_brief",
                name = "Morning Readiness",
                description = "Check battery/network status and summarize selected notifications.",
                triggerPhrase = "morning readiness",
                triggerType = RoutineTriggerType.SCHEDULED_DAILY,
                scheduleHour = 8,
                scheduleMinute = 0,
                steps = listOf(
                    RoutineActionStep(0, "get_device_status", "{}", "Check battery & network"),
                    RoutineActionStep(1, "read_notifications", "{}", "Summarize notifications")
                )
            )
        )
        defaults.forEach { routineDao.upsertRoutine(it.toEntity()) }
    }

    private fun RoutineEntity.toDomain() = RoutineDefinition(
        id = id,
        name = name,
        description = description,
        triggerPhrase = triggerPhrase,
        triggerType = runCatching { RoutineTriggerType.valueOf(triggerType) }.getOrDefault(RoutineTriggerType.MANUAL_OR_VOICE),
        scheduleHour = scheduleHour,
        scheduleMinute = scheduleMinute,
        conditionBatteryMin = conditionBatteryMin,
        conditionWifiRequired = conditionWifiRequired,
        steps = runCatching { json.decodeFromString<List<RoutineActionStep>>(stepsJson) }.getOrDefault(emptyList()),
        enabled = enabled,
        lastRunAtMs = lastRunAtMs,
        createdAtMs = createdAtMs
    )

    private fun RoutineDefinition.toEntity() = RoutineEntity(
        id = id,
        name = name,
        description = description,
        triggerPhrase = triggerPhrase,
        triggerType = triggerType.name,
        scheduleHour = scheduleHour,
        scheduleMinute = scheduleMinute,
        conditionBatteryMin = conditionBatteryMin,
        conditionWifiRequired = conditionWifiRequired,
        stepsJson = json.encodeToString(steps),
        enabled = enabled,
        lastRunAtMs = lastRunAtMs,
        createdAtMs = createdAtMs
    )

    private fun RoutineRunRecord.toEntity() = RoutineRunEntity(
        id = id,
        routineId = routineId,
        routineName = routineName,
        status = status.name,
        summary = summary,
        startedAtMs = startedAtMs,
        finishedAtMs = finishedAtMs
    )
}

@HiltWorker
class ScheduledRoutineWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted params: WorkerParameters,
    private val routineDao: RoutineDao,
    private val automationRepository: AutomationRepository
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val cal = Calendar.getInstance()
        val hour = cal.get(Calendar.HOUR_OF_DAY)
        val minute = cal.get(Calendar.MINUTE)
        val routines = routineDao.getEnabledRoutines()
        routines.forEach { r ->
            if (r.triggerType == RoutineTriggerType.SCHEDULED_DAILY.name &&
                r.scheduleHour == hour &&
                r.scheduleMinute != null &&
                kotlin.math.abs(r.scheduleMinute!! - minute) <= 15
            ) {
                val last = r.lastRunAtMs ?: 0L
                if (System.currentTimeMillis() - last > 3_600_000L) {
                    automationRepository.runRoutine(r.id)
                }
            }
        }
        return Result.success()
    }
}
