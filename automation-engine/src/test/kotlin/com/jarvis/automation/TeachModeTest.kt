package com.jarvis.automation

import android.content.Context
import com.google.common.truth.Truth.assertThat
import com.jarvis.core.database.RoutineDao
import com.jarvis.core.database.RoutineEntity
import com.jarvis.core.database.RoutineRunEntity
import io.mockk.mockk
import kotlinx.coroutines.flow.flowOf
import kotlinx.serialization.json.Json
import org.junit.Test

class TeachModeTest {

    @Test
    fun `compiles natural language focus instruction into validated tool steps`() {
        val dao = object : RoutineDao {
            override fun observeRoutines() = flowOf(emptyList<RoutineEntity>())
            override suspend fun getEnabledRoutines() = emptyList<RoutineEntity>()
            override suspend fun getRoutine(id: String): RoutineEntity? = null
            override suspend fun upsertRoutine(entity: RoutineEntity) = Unit
            override suspend fun setEnabled(id: String, enabled: Boolean) = Unit
            override suspend fun deleteRoutine(id: String) = Unit
            override fun observeRuns() = flowOf(emptyList<RoutineRunEntity>())
            override suspend fun insertRun(run: RoutineRunEntity) = Unit
        }
        val repo = AutomationRepository(
            context = mockk<Context>(relaxed = true),
            routineDao = dao,
            deviceToolExecutor = mockk(relaxed = true),
            contextEngine = mockk(relaxed = true),
            json = Json { ignoreUnknownKeys = true }
        )

        val compiled = repo.compileTeachModeRoutine(
            name = "Focus Mode",
            instruction = "DND + open Notion app + 50-minute timer"
        )

        assertThat(compiled.steps).hasSize(3)
        assertThat(compiled.steps[0].toolId).isEqualTo("set_dnd")
        assertThat(compiled.steps[1].toolId).isEqualTo("open_app")
        assertThat(compiled.steps[2].toolId).isEqualTo("set_timer")
        assertThat(compiled.steps[2].argumentsJson).contains("3000")
    }
}
