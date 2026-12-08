package io.legado.app.base

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.os.Build
import android.os.LocaleList
import io.legado.app.constant.PreferKey
import io.legado.app.help.config.fontScaleFromLevel
import io.legado.app.utils.getPrefInt
import io.legado.app.utils.getPrefString
import io.legado.app.utils.sysConfiguration
import java.util.Locale


@Suppress("unused")
object AppContextWrapper {

    /**
     * 同步进程级 Locale（java.util.Locale 与 API 24+ android.os.LocaleList）。
     *
     * CMP 1.11 的 DefaultComposeEnvironment 经 AndroidLocaleDelegateAPI24 读
     * android.os.LocaleList.getDefault()，getSystemEnvironment 读 java.util.Locale.getDefault()；
     * 仅调 Locale.setDefault 会残留旧系统语言在 LocaleList，且启动/配置变更期间可能被框架重置，
     * 故统一走本入口双写并在 App/Activity 生命周期内重新校准。
     */
    @SuppressLint("ObsoleteSdkInt")
    fun applyProcessLocale(context: Context): Locale {
        val targetLocale = getSetLocale(context)
        Locale.setDefault(targetLocale)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            LocaleList.setDefault(LocaleList(targetLocale))
        }
        return targetLocale
    }

    @SuppressLint("ObsoleteSdkInt", "AppBundleLocaleChanges")
    fun wrap(context: Context): Context {
        val resources: Resources = context.resources
        // 拷贝 Configuration 而非原地修改，避免破坏 AppCompatDelegateImpl.attachBaseContext2 的 delta 计算
        val configuration = Configuration(resources.configuration)
        val targetLocale = applyProcessLocale(context)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            configuration.setLocale(targetLocale)
            configuration.setLocales(LocaleList(targetLocale))
        } else {
            @Suppress("DEPRECATION")
            configuration.locale = targetLocale
        }
        configuration.fontScale = getFontScale(context)
        return context.createConfigurationContext(configuration)
    }

    fun getFontScale(context: Context): Float =
        fontScaleFromLevel(context.getPrefInt(PreferKey.fontScale)) ?: sysConfiguration.fontScale

    /**
     * 当前系统语言
     */
    @SuppressLint("ObsoleteSdkInt")
    private fun getSystemLocale(): Locale {
        val locale: Locale
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) { //7.0有多语言设置获取顶部的语言
            locale = sysConfiguration.locales.get(0)
        } else {
            @Suppress("DEPRECATION")
            locale = sysConfiguration.locale
        }
        return locale
    }

    /**
     * 当前App语言
     */
    @SuppressLint("ObsoleteSdkInt")
    private fun getAppLocale(context: Context): Locale {
        val locale: Locale
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            locale = context.resources.configuration.locales[0]
        } else {
            @Suppress("DEPRECATION")
            locale = context.resources.configuration.locale
        }
        return locale

    }

    /**
     * 当前设置语言
     */
    private fun getSetLocale(context: Context): Locale {
        return when (context.getPrefString(PreferKey.language)) {
            "zh" -> Locale.SIMPLIFIED_CHINESE
            "tw" -> Locale.TRADITIONAL_CHINESE
            "en" -> Locale.ENGLISH
            else -> getSystemLocale()
        }
    }

    /**
     * 判断App语言和设置语言是否相同
     */
    fun isSameWithSetting(context: Context): Boolean {
        val locale = getAppLocale(context)
        val language = locale.language
        val country = locale.country
        val pfLocale = getSetLocale(context)
        val pfLanguage = pfLocale.language
        val pfCountry = pfLocale.country
        return language == pfLanguage && country == pfCountry
    }

}