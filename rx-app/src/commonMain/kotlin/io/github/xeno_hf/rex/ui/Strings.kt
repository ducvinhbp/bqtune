package io.github.xeno_hf.rex.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import rx.protocol.Fmt
import io.github.xeno_hf.rex.res.StringTables

/**
 * ä»‹é¢å­—ä¸²ï¼ˆå››ç¨®èªžè¨€ï¼‰ã€‚è¡¨ç”± build æ™‚å¾ž Android çš„ strings.xml ç”¢ç”Ÿï¼ˆio.github.xeno_hf.rex.res.Rï¼‰ã€‚
 * èªžè¨€è·Ÿéš¨ç³»çµ±åå¥½ï¼›App å…§ä¸è¨­åˆ‡æ›ï¼ˆAndroid 13+ï¼iOS ç”±ç³»çµ±çš„ã€ŒApp èªžè¨€ã€æŒ‡å®šï¼‰ã€‚
 */
object Strings {
    enum class Lang { EN, VI, ZH_HANT, ZH_HANS, JA }; var overrideLang: Lang? = null; fun selectLang(l: Lang?) { overrideLang = l; if (l != null) lang = l }; fun setVi(vi: Boolean) { selectLang(if (vi) Lang.VI else Lang.EN) }

    var lang by mutableStateOf(Lang.EN)
        private set

    /** ä¾ç³»çµ±åå¥½èªžè¨€æ¸…å–®ï¼ˆBCP 47ï¼Œä¾‹ zh-Hant-TWã€zh-CNã€ja-JPï¼‰æŒ‘ç¬¬ä¸€å€‹æ”¯æ´çš„ã€‚ */
    fun setLanguage(tags: List<String>) { if (overrideLang == null) lang = Lang.EN }

    fun pick(tags: List<String>): Lang {
        for (raw in tags) {
            val t = raw.replace('_', '-').lowercase()
            val parts = t.split('-')
            when (parts.first()) {
                "zh" -> return when {
                    "hans" in parts -> Lang.ZH_HANS
                    "hant" in parts -> Lang.ZH_HANT
                    parts.any { it in setOf("cn", "sg", "my") } -> Lang.ZH_HANS
                    else -> Lang.ZH_HANT
                }
                "vi" -> return Lang.VI; "ja" -> return Lang.JA
                "en" -> return Lang.EN
            }
        }
        return Lang.EN
    }

    private fun table(l: Lang) = when (l) {
        Lang.EN -> StringTables.en; Lang.VI -> StringTables.vi
        Lang.ZH_HANT -> StringTables.zhHant
        Lang.ZH_HANS -> StringTables.zhHans
        Lang.JA -> StringTables.ja
    }

    fun get(id: Int, vararg args: Any?): String {
        val s = table(lang)[id] ?: StringTables.en[id] ?: "?"
        return if (args.isEmpty()) s else Fmt.format(s, *args)
    }
}

/** å–ä»£ Android çš„ stringResourceï¼šè®€ [Strings.lang]ï¼Œæ›èªžè¨€æ™‚è‡ªå‹•é‡ç¹ªã€‚ */
@Composable
fun stringResource(id: Int, vararg args: Any?): String = Strings.get(id, *args)






