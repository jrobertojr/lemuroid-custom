package com.swordfish.lemuroid.app.shared.coreoptions

import android.content.Context
import com.swordfish.lemuroid.lib.library.ExposedSetting
import java.io.Serializable

data class LemuroidCoreOption(
    private val exposedSetting: ExposedSetting,
    private val coreOption: CoreOption,
    val coreName: String = "",
    private val storageName: String = exposedSetting.key,
    private val resetValue: String = coreOption.optionValues.firstOrNull() ?: coreOption.variable.value,
) : Serializable {
    fun resetSnapshot(): LemuroidCoreOption = copy(coreOption = coreOption.copy(variable = coreOption.variable.copy(value = resetValue)))

    fun getStorageName(): String = storageName

    fun getResetValue(): String = resetValue

    fun getFallbackValue(preferences: android.content.SharedPreferences, systemID: String): String =
        if (preferences.getBoolean(com.swordfish.lemuroid.lib.core.CoreVariablesManager.computeLegacyResetKey(systemID, coreName), false)) resetValue
        else getCurrentValue()

    fun getKey(): String {
        return exposedSetting.key
    }

    fun getDisplayName(context: Context): String {
        return if (exposedSetting.titleId == 0) coreOption.name else context.getString(exposedSetting.titleId)
    }

    fun getEntries(context: Context): List<String> = coreOption.optionValues.map { value ->
        exposedSetting.values.firstOrNull { it.key == value }?.let { context.getString(it.titleId) } ?: value
    }

    fun getEntriesValues(): List<String> = coreOption.optionValues

    fun getCurrentValue(): String {
        return coreOption.variable.value
    }

    fun getCurrentIndex(): Int {
        return maxOf(getEntriesValues().indexOf(getCurrentValue()), 0)
    }

}
