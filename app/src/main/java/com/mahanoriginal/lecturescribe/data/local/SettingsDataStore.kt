package com.mahanoriginal.lecturescribe.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.mahanoriginal.lecturescribe.domain.model.LanguageHint
import com.mahanoriginal.lecturescribe.domain.model.QuotaUsage
import com.mahanoriginal.lecturescribe.domain.model.SummaryLanguage
import com.mahanoriginal.lecturescribe.domain.model.SummaryLength
import com.mahanoriginal.lecturescribe.domain.model.ThemeMode
import com.mahanoriginal.lecturescribe.domain.model.UserSettings
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.LocalDate
import java.time.ZoneId

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "lecturescribe_settings"
)

class SettingsDataStore(private val context: Context) {

    private val pacificZone: ZoneId = ZoneId.of("America/Los_Angeles")

    private object Keys {
        val DEFAULT_LANGUAGE_HINT = stringPreferencesKey("default_language_hint")
        val SUMMARY_LANGUAGE = stringPreferencesKey("summary_language")
        val SUMMARY_LENGTH = stringPreferencesKey("summary_length")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val USE_JALALI_DATE = booleanPreferencesKey("use_jalali_date")
        val TRANSCRIPT_FONT_SIZE = floatPreferencesKey("transcript_font_size")

        val QUOTA_PACIFIC_DATE = stringPreferencesKey("quota_pacific_date")
        val QUOTA_TRANSCRIBE_USED = intPreferencesKey("quota_transcribe_used")
        val QUOTA_SUMMARIZE_USED = intPreferencesKey("quota_summarize_used")
    }

    val settingsFlow: Flow<UserSettings> = context.settingsDataStore.data.map { prefs ->
        UserSettings(
            defaultLanguageHint = prefs[Keys.DEFAULT_LANGUAGE_HINT]
                ?.let { runCatching { LanguageHint.valueOf(it) }.getOrNull() }
                ?: LanguageHint.FA_EN,
            summaryLanguage = prefs[Keys.SUMMARY_LANGUAGE]
                ?.let { runCatching { SummaryLanguage.valueOf(it) }.getOrNull() }
                ?: SummaryLanguage.AUTO,
            summaryLength = prefs[Keys.SUMMARY_LENGTH]
                ?.let { runCatching { SummaryLength.valueOf(it) }.getOrNull() }
                ?: SummaryLength.STANDARD,
            themeMode = prefs[Keys.THEME_MODE]
                ?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() }
                ?: ThemeMode.SYSTEM,
            useJalaliDate = prefs[Keys.USE_JALALI_DATE] ?: true,
            transcriptFontSizeSp = prefs[Keys.TRANSCRIPT_FONT_SIZE] ?: 16f
        )
    }

    val quotaFlow: Flow<QuotaUsage> = context.settingsDataStore.data.map { prefs ->
        val todayPacific = currentPacificDate()
        val storedDate = prefs[Keys.QUOTA_PACIFIC_DATE]
        if (storedDate == todayPacific) {
            QuotaUsage(
                transcribeUsed = prefs[Keys.QUOTA_TRANSCRIBE_USED] ?: 0,
                summarizeUsed = prefs[Keys.QUOTA_SUMMARIZE_USED] ?: 0,
                pacificDate = todayPacific
            )
        } else {
            QuotaUsage(
                transcribeUsed = 0,
                summarizeUsed = 0,
                pacificDate = todayPacific
            )
        }
    }

    suspend fun setDefaultLanguageHint(hint: LanguageHint) {
        context.settingsDataStore.edit { it[Keys.DEFAULT_LANGUAGE_HINT] = hint.name }
    }

    suspend fun setSummaryLanguage(language: SummaryLanguage) {
        context.settingsDataStore.edit { it[Keys.SUMMARY_LANGUAGE] = language.name }
    }

    suspend fun setSummaryLength(length: SummaryLength) {
        context.settingsDataStore.edit { it[Keys.SUMMARY_LENGTH] = length.name }
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.settingsDataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }

    suspend fun setUseJalaliDate(useJalali: Boolean) {
        context.settingsDataStore.edit { it[Keys.USE_JALALI_DATE] = useJalali }
    }

    suspend fun setTranscriptFontSize(sizeSp: Float) {
        context.settingsDataStore.edit { it[Keys.TRANSCRIPT_FONT_SIZE] = sizeSp.coerceIn(12f, 26f) }
    }

    suspend fun incrementTranscribeQuota() {
        val todayPacific = currentPacificDate()
        context.settingsDataStore.edit { prefs ->
            val stored = prefs[Keys.QUOTA_PACIFIC_DATE]
            if (stored != todayPacific) {
                prefs[Keys.QUOTA_PACIFIC_DATE] = todayPacific
                prefs[Keys.QUOTA_TRANSCRIBE_USED] = 1
                prefs[Keys.QUOTA_SUMMARIZE_USED] = 0
            } else {
                prefs[Keys.QUOTA_TRANSCRIBE_USED] = (prefs[Keys.QUOTA_TRANSCRIBE_USED] ?: 0) + 1
            }
        }
    }

    suspend fun incrementSummarizeQuota() {
        val todayPacific = currentPacificDate()
        context.settingsDataStore.edit { prefs ->
            val stored = prefs[Keys.QUOTA_PACIFIC_DATE]
            if (stored != todayPacific) {
                prefs[Keys.QUOTA_PACIFIC_DATE] = todayPacific
                prefs[Keys.QUOTA_TRANSCRIBE_USED] = 0
                prefs[Keys.QUOTA_SUMMARIZE_USED] = 1
            } else {
                prefs[Keys.QUOTA_SUMMARIZE_USED] = (prefs[Keys.QUOTA_SUMMARIZE_USED] ?: 0) + 1
            }
        }
    }

    private fun currentPacificDate(): String = LocalDate.now(pacificZone).toString()
}
