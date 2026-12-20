package com.example.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import androidx.datastore.preferences.core.longPreferencesKey
import com.example.domain.model.CustomInterestCategory
import com.example.domain.model.FacebookItemKind
import com.example.domain.model.FilteringConfig
import com.example.domain.model.FilteringPreset
import com.example.domain.model.OperatingMode
import com.example.domain.model.SavedReaderBookmark
import com.example.domain.model.ThemePreference
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject

private val Context.waveDataStore: DataStore<Preferences> by preferencesDataStore(name = "wave_local_prefs")

/**
 * Strictly local DataStore repository storing only user preferences and compact numeric summaries.
 * Never persists raw posts, screenshots, or user browsing archives.
 */
class WavePreferencesRepository(private val context: Context) {

    companion object {
        const val PAUSE_LOCK_DURATION_MS = 30L * 60L * 1000L
    }

    private object Keys {
        val FILTERING_ENABLED = booleanPreferencesKey("filtering_enabled")
        val PRESET = stringPreferencesKey("preset")
        val TRIGGER_COUNT = intPreferencesKey("trigger_count")
        val WINDOW_SIZE = intPreferencesKey("window_size")
        val REDUCED_MINUTES = intPreferencesKey("reduced_minutes")
        val LIMITED_COOLDOWN_MINUTES = intPreferencesKey("limited_cooldown_minutes")
        val SIMILARITY_THRESHOLD = floatPreferencesKey("similarity_threshold")
        val FILTER_TEXT_IMAGES = booleanPreferencesKey("filter_text_images")
        val FILTER_PATTERNS = booleanPreferencesKey("filter_patterns")
        val FLOATING_HINTS = booleanPreferencesKey("floating_hints")
        val LOW_POWER_MODE = booleanPreferencesKey("low_power_mode")
        val PREFERRED_MODE = stringPreferencesKey("preferred_mode")
        val THEME_PREF = stringPreferencesKey("theme_pref")
        val ONBOARDING_COMPLETED = booleanPreferencesKey("onboarding_completed")
        val EXCLUDED_TOPICS = stringSetPreferencesKey("excluded_topics")
        val BLOCKED_TOPICS = stringSetPreferencesKey("blocked_topics")
        val BLOCKED_KEYWORDS = stringSetPreferencesKey("blocked_keywords")
        val PREFERRED_TOPICS = stringSetPreferencesKey("preferred_topics")
        val PREFERRED_KEYWORDS = stringSetPreferencesKey("preferred_keywords")
        val FOCUS_ONLY_ON_INTERESTS = booleanPreferencesKey("focus_only_on_interests")
        val TOPIC_AFFINITY_JSON = stringPreferencesKey("topic_affinity_json")
        val HAS_COMPLETED_INTEREST_SETUP = booleanPreferencesKey("has_completed_interest_setup")
        val LIFETIME_ANALYZED = intPreferencesKey("lifetime_analyzed")
        val LIFETIME_COLLAPSED = intPreferencesKey("lifetime_collapsed")
        val SAVED_BOOKMARKS_JSON = stringPreferencesKey("saved_bookmarks_json")
        val CUSTOM_CATEGORIES_JSON = stringPreferencesKey("custom_categories_json")
        val PAUSE_LOCK_STARTED_AT_MS = longPreferencesKey("pause_lock_started_at_ms")
    }

    val configFlow: Flow<FilteringConfig> = context.waveDataStore.data.map { prefs ->
        buildFilteringConfig(prefs)
    }

    private fun buildFilteringConfig(prefs: Preferences): FilteringConfig = FilteringConfig(
        filteringEnabled = prefs[Keys.FILTERING_ENABLED] ?: true,
        preset = prefs[Keys.PRESET]?.let { runCatching { FilteringPreset.valueOf(it) }.getOrNull() }
            ?: FilteringPreset.BALANCED,
        triggerCountInWindow = prefs[Keys.TRIGGER_COUNT] ?: 4,
        rollingWindowSize = prefs[Keys.WINDOW_SIZE] ?: 10,
        reducedDurationMinutes = prefs[Keys.REDUCED_MINUTES] ?: 10,
        limitedCooldownMinutes = prefs[Keys.LIMITED_COOLDOWN_MINUTES] ?: 30,
        similarityThreshold = prefs[Keys.SIMILARITY_THRESHOLD] ?: 0.72f,
        filterTextAndImages = prefs[Keys.FILTER_TEXT_IMAGES] ?: true,
        filterContentPatterns = prefs[Keys.FILTER_PATTERNS] ?: true,
        floatingHintsEnabled = prefs[Keys.FLOATING_HINTS] ?: true,
        lowPowerMode = prefs[Keys.LOW_POWER_MODE] ?: false,
        preferredMode = prefs[Keys.PREFERRED_MODE]?.let { runCatching { OperatingMode.valueOf(it) }.getOrNull() }
            ?: OperatingMode.FILTERED_BROWSING,
        themePreference = prefs[Keys.THEME_PREF]?.let { runCatching { ThemePreference.valueOf(it) }.getOrNull() }
            ?: ThemePreference.SYSTEM,
        onboardingCompleted = prefs[Keys.ONBOARDING_COMPLETED] ?: false,
        excludedTopicIds = prefs[Keys.EXCLUDED_TOPICS] ?: emptySet(),
        blockedTopicIds = prefs[Keys.BLOCKED_TOPICS] ?: emptySet(),
        blockedKeywords = prefs[Keys.BLOCKED_KEYWORDS] ?: emptySet(),
        preferredTopicIds = prefs[Keys.PREFERRED_TOPICS] ?: emptySet(),
        preferredKeywords = prefs[Keys.PREFERRED_KEYWORDS] ?: emptySet(),
        focusOnlyOnInterests = prefs[Keys.FOCUS_ONLY_ON_INTERESTS] ?: false,
        topicAffinityScores = parseAffinityJson(prefs[Keys.TOPIC_AFFINITY_JSON]),
        hasCompletedInterestSetup = prefs[Keys.HAS_COMPLETED_INTEREST_SETUP] ?: false
    )

    val savedSummaryFlow: Flow<Pair<Int, Int>> = context.waveDataStore.data.map { prefs ->
        Pair(prefs[Keys.LIFETIME_ANALYZED] ?: 0, prefs[Keys.LIFETIME_COLLAPSED] ?: 0)
    }

    val savedBookmarksFlow: Flow<List<SavedReaderBookmark>> = context.waveDataStore.data.map { prefs ->
        parseBookmarksJson(prefs[Keys.SAVED_BOOKMARKS_JSON])
    }

    val customCategoriesFlow: Flow<List<CustomInterestCategory>> = context.waveDataStore.data.map { prefs ->
        parseCustomCategoriesJson(prefs[Keys.CUSTOM_CATEGORIES_JSON])
    }

    val pauseLockStartedAtMsFlow: Flow<Long> = context.waveDataStore.data.map { prefs ->
        prefs[Keys.PAUSE_LOCK_STARTED_AT_MS] ?: 0L
    }

    suspend fun ensurePauseLockStarted(nowMs: Long = System.currentTimeMillis()): Long {
        var resolved = nowMs
        context.waveDataStore.edit { prefs ->
            val existing = prefs[Keys.PAUSE_LOCK_STARTED_AT_MS] ?: 0L
            if (existing <= 0L) {
                prefs[Keys.PAUSE_LOCK_STARTED_AT_MS] = nowMs
                resolved = nowMs
            } else {
                resolved = existing
            }
        }
        return resolved
    }

    suspend fun resetPauseLockStart(nowMs: Long = System.currentTimeMillis()) {
        context.waveDataStore.edit { prefs ->
            prefs[Keys.PAUSE_LOCK_STARTED_AT_MS] = nowMs
        }
    }

    suspend fun addCustomCategory(category: CustomInterestCategory) {
        context.waveDataStore.edit { prefs ->
            val current = parseCustomCategoriesJson(prefs[Keys.CUSTOM_CATEGORIES_JSON]).toMutableList()
            current.removeAll { it.id == category.id || it.name.equals(category.name, ignoreCase = true) }
            current.add(0, category)
            if (current.size > 30) {
                current.removeAt(current.lastIndex)
            }
            prefs[Keys.CUSTOM_CATEGORIES_JSON] = encodeCustomCategoriesJson(current)
        }
    }

    suspend fun deleteCustomCategory(categoryId: String) {
        context.waveDataStore.edit { prefs ->
            val current = parseCustomCategoriesJson(prefs[Keys.CUSTOM_CATEGORIES_JSON])
                .filterNot { it.id == categoryId }
            prefs[Keys.CUSTOM_CATEGORIES_JSON] = encodeCustomCategoriesJson(current)
        }
    }

    suspend fun toggleBookmark(bookmark: SavedReaderBookmark) {
        context.waveDataStore.edit { prefs ->
            val current = parseBookmarksJson(prefs[Keys.SAVED_BOOKMARKS_JSON]).toMutableList()
            val existingIdx = current.indexOfFirst { it.id == bookmark.id }
            if (existingIdx >= 0) {
                current.removeAt(existingIdx)
            } else {
                current.add(0, bookmark)
                if (current.size > 60) {
                    current.removeAt(current.lastIndex)
                }
            }
            prefs[Keys.SAVED_BOOKMARKS_JSON] = encodeBookmarksJson(current)
        }
    }

    suspend fun updateConfig(transform: (FilteringConfig) -> FilteringConfig) {
        context.waveDataStore.edit { prefs ->
            val current = buildFilteringConfig(prefs)
            val updated = transform(current)
            prefs[Keys.FILTERING_ENABLED] = updated.filteringEnabled
            prefs[Keys.PRESET] = updated.preset.name
            prefs[Keys.TRIGGER_COUNT] = updated.triggerCountInWindow
            prefs[Keys.WINDOW_SIZE] = updated.rollingWindowSize
            prefs[Keys.REDUCED_MINUTES] = updated.reducedDurationMinutes
            prefs[Keys.LIMITED_COOLDOWN_MINUTES] = updated.limitedCooldownMinutes
            prefs[Keys.SIMILARITY_THRESHOLD] = updated.similarityThreshold
            prefs[Keys.FILTER_TEXT_IMAGES] = updated.filterTextAndImages
            prefs[Keys.FILTER_PATTERNS] = updated.filterContentPatterns
            prefs[Keys.FLOATING_HINTS] = updated.floatingHintsEnabled
            prefs[Keys.LOW_POWER_MODE] = updated.lowPowerMode
            prefs[Keys.PREFERRED_MODE] = updated.preferredMode.name
            prefs[Keys.THEME_PREF] = updated.themePreference.name
            prefs[Keys.ONBOARDING_COMPLETED] = updated.onboardingCompleted
            prefs[Keys.EXCLUDED_TOPICS] = updated.excludedTopicIds
            prefs[Keys.BLOCKED_TOPICS] = updated.blockedTopicIds
            prefs[Keys.BLOCKED_KEYWORDS] = updated.blockedKeywords
            prefs[Keys.PREFERRED_TOPICS] = updated.preferredTopicIds
            prefs[Keys.PREFERRED_KEYWORDS] = updated.preferredKeywords
            prefs[Keys.FOCUS_ONLY_ON_INTERESTS] = updated.focusOnlyOnInterests
            prefs[Keys.TOPIC_AFFINITY_JSON] = encodeAffinityJson(updated.topicAffinityScores)
            prefs[Keys.HAS_COMPLETED_INTEREST_SETUP] = updated.hasCompletedInterestSetup
        }
    }

    suspend fun saveCompactSummary(analyzed: Int, collapsed: Int) {
        context.waveDataStore.edit { prefs ->
            prefs[Keys.LIFETIME_ANALYZED] = analyzed
            prefs[Keys.LIFETIME_COLLAPSED] = collapsed
        }
    }

    suspend fun clearStatisticsAndWaveData() {
        context.waveDataStore.edit { prefs ->
            prefs[Keys.LIFETIME_ANALYZED] = 0
            prefs[Keys.LIFETIME_COLLAPSED] = 0
            prefs[Keys.EXCLUDED_TOPICS] = emptySet()
            prefs.remove(Keys.TOPIC_AFFINITY_JSON)
            prefs.remove(Keys.SAVED_BOOKMARKS_JSON)
            prefs.remove(Keys.CUSTOM_CATEGORIES_JSON)
        }
    }

    suspend fun clearAllLocalData() {
        context.waveDataStore.edit { it.clear() }
    }

    private fun parseAffinityJson(raw: String?): Map<String, Float> {
        if (raw.isNullOrBlank()) return emptyMap()
        return runCatching {
            val obj = JSONObject(raw)
            val result = LinkedHashMap<String, Float>()
            val keys = obj.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val value = obj.optDouble(key, Double.NaN)
                if (!value.isNaN() && !value.isInfinite()) {
                    result[key] = value.toFloat().coerceIn(-1f, 2f)
                }
            }
            result
        }.getOrDefault(emptyMap())
    }

    private fun encodeAffinityJson(scores: Map<String, Float>): String {
        val obj = JSONObject()
        scores.forEach { (key, value) ->
            if (value.isFinite()) {
                obj.put(key, value.coerceIn(-1f, 2f).toDouble())
            }
        }
        return obj.toString()
    }

    private fun parseCustomCategoriesJson(raw: String?): List<CustomInterestCategory> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val id = obj.optString("id")
                    val name = obj.optString("name")
                    if (id.isBlank() || name.isBlank()) continue
                    add(
                        CustomInterestCategory(
                            id = id,
                            name = name,
                            seedPhrases = obj.optString("seedPhrases", ""),
                            createdAtMs = obj.optLong("createdAtMs", 0L)
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun encodeCustomCategoriesJson(items: List<CustomInterestCategory>): String {
        val arr = JSONArray()
        items.forEach { item ->
            arr.put(
                JSONObject()
                    .put("id", item.id)
                    .put("name", item.name)
                    .put("seedPhrases", item.seedPhrases)
                    .put("createdAtMs", item.createdAtMs)
            )
        }
        return arr.toString()
    }

    private fun parseBookmarksJson(raw: String?): List<SavedReaderBookmark> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val id = obj.optString("id")
                    if (id.isBlank()) continue
                    add(
                        SavedReaderBookmark(
                            id = id,
                            author = obj.optString("author", "منشور محفوظ"),
                            groupName = obj.optString("groupName").takeIf { it.isNotBlank() },
                            text = obj.optString("text", ""),
                            permalinkUrl = obj.optString("permalinkUrl", "https://m.facebook.com/"),
                            imageUrl = obj.optString("imageUrl").takeIf { it.isNotBlank() },
                            videoDuration = obj.optString("videoDuration").takeIf { it.isNotBlank() },
                            kind = runCatching {
                                FacebookItemKind.valueOf(obj.optString("kind", "POST"))
                            }.getOrDefault(FacebookItemKind.POST),
                            timestampLabel = obj.optString("timestampLabel", "")
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun encodeBookmarksJson(items: List<SavedReaderBookmark>): String {
        val arr = JSONArray()
        items.forEach { item ->
            arr.put(
                JSONObject()
                    .put("id", item.id)
                    .put("author", item.author)
                    .put("groupName", item.groupName ?: "")
                    .put("text", item.text.take(400))
                    .put("permalinkUrl", item.permalinkUrl)
                    .put("imageUrl", item.imageUrl ?: "")
                    .put("videoDuration", item.videoDuration ?: "")
                    .put("kind", item.kind.name)
                    .put("timestampLabel", item.timestampLabel)
            )
        }
        return arr.toString()
    }
}
