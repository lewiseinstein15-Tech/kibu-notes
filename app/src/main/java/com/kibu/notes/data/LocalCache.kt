package com.kibu.notes.data

import android.content.Context
import androidx.core.content.edit
import com.kibu.notes.data.models.AcademicUnit
import com.kibu.notes.data.models.Programme
import com.kibu.notes.data.models.ProgrammeUnit
import com.kibu.notes.data.models.Resource
import com.kibu.notes.data.models.School
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

object LocalCache {
    private const val PREFS = "supabase_local_cache"
    private const val SAVED_AT_SUFFIX = "_saved_at"

    /** Cache keys, named once so the writers and the freshness checks cannot drift apart. */
    const val KEY_SCHOOLS = "schools"
    const val KEY_PROGRAMMES = "programmes"
    const val KEY_UNITS = "units"
    const val KEY_RESOURCES = "resources"

    fun programmeUnitsKey(programmeId: String) = "programme_units_$programmeId"

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun saveSchools(context: Context, list: List<School>) {
        save(context, KEY_SCHOOLS, list, School.serializer())
    }

    fun loadSchools(context: Context): List<School>? {
        return load(context, KEY_SCHOOLS, School.serializer())
    }

    fun saveProgrammes(context: Context, list: List<Programme>) {
        save(context, KEY_PROGRAMMES, list, Programme.serializer())
    }

    fun loadProgrammes(context: Context): List<Programme>? {
        return load(context, KEY_PROGRAMMES, Programme.serializer())
    }

    fun saveUnits(context: Context, list: List<AcademicUnit>) {
        save(context, KEY_UNITS, list, AcademicUnit.serializer())
    }

    fun loadUnits(context: Context): List<AcademicUnit>? {
        return load(context, KEY_UNITS, AcademicUnit.serializer())
    }

    fun saveProgrammeUnits(context: Context, programmeId: String, list: List<ProgrammeUnit>) {
        save(context, programmeUnitsKey(programmeId), list, ProgrammeUnit.serializer())
    }

    fun loadProgrammeUnits(context: Context, programmeId: String): List<ProgrammeUnit>? {
        return load(context, programmeUnitsKey(programmeId), ProgrammeUnit.serializer())
    }

    fun saveResources(context: Context, list: List<Resource>) {
        save(context, KEY_RESOURCES, list, Resource.serializer())
    }

    fun loadResources(context: Context): List<Resource>? {
        return load(context, KEY_RESOURCES, Resource.serializer())
    }

    /**
     * When [key] was last written, or 0 when it never was. The timestamp is
     * written in the same commit as the data, so it can never describe an
     * older write.
     */
    fun savedAt(context: Context, key: String): Long =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getLong(key + SAVED_AT_SUFFIX, 0L)

    /** True when [key] was written less than [maxAgeMs] ago. */
    fun isFresh(context: Context, key: String, maxAgeMs: Long): Boolean =
        System.currentTimeMillis() - savedAt(context, key) < maxAgeMs

    private fun <T> save(context: Context, key: String, list: List<T>, serializer: KSerializer<T>) {
        runCatching {
            val str = json.encodeToString(ListSerializer(serializer), list)
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit {
                putString(key, str)
                putLong(key + SAVED_AT_SUFFIX, System.currentTimeMillis())
            }
        }
    }

    private fun <T> load(context: Context, key: String, serializer: KSerializer<T>): List<T>? {
        return runCatching {
            val str = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString(key, null) ?: return null
            json.decodeFromString(ListSerializer(serializer), str)
        }.getOrNull()
    }
}
