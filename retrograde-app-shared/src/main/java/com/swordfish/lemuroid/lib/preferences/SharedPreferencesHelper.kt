package com.swordfish.lemuroid.lib.preferences

import android.content.Context
import android.content.SharedPreferences
import androidx.preference.PreferenceManager
import com.frybits.harmony.getHarmonySharedPreferences
import com.swordfish.lemuroid.common.preferences.SharedPreferencesDataStore
import com.swordfish.lemuroid.lib.R

object SharedPreferencesHelper {
    @Volatile
    private var cachedAppContext: Context? = null

    @Volatile
    private var cachedPrefs: SharedPreferences? = null

    fun getSharedPreferences(context: Context): SharedPreferences {
        val appContext = context.applicationContext ?: context
        val existing = cachedPrefs
        if (existing != null && cachedAppContext === appContext) {
            return existing
        }
        return synchronized(this) {
            val secondCheck = cachedPrefs
            if (secondCheck != null && cachedAppContext === appContext) {
                secondCheck
            } else {
                val created =
                    appContext.getHarmonySharedPreferences(
                        appContext.getString(R.string.pref_file_harmony_options),
                    )
                cachedAppContext = appContext
                cachedPrefs = created
                created
            }
        }
    }

    fun getSharedPreferencesDataStore(context: Context): SharedPreferencesDataStore {
        return SharedPreferencesDataStore(getSharedPreferences(context))
    }

    /** Default shared preferences does not work with multi-process. It's currently used only for
     *  stored directory which are only read in the main process.*/
    @Deprecated("Uses standard preference manager. This is not supported in multi-processes.")
    fun getLegacySharedPreferences(context: Context): SharedPreferences {
        return PreferenceManager.getDefaultSharedPreferences(context)
    }
}
