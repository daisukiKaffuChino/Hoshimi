package io.github.daisukikaffuchino.hoshimi.tools

import java.net.URLEncoder

/**
 * Reverse image search URL builders covering all 7 engines specified in Spec 03.
 */
enum class ImageSearchEngine(val displayName: String, private val template: String) {
    GOOGLE_LENS("Google Lens", "https://lens.google.com/uploadbyurl?url=%s"),
    BAIDU("百度识图", "https://graph.baidu.com/details?isfromtusoupc=1&tn=pc&carousel=0&image=%s"),
    TINEYE("TinEye", "https://tineye.com/search?url=%s"),
    IQDB("IQDB", "https://iqdb.org/?url=%s"),
    IQDB_3D("IQDB 3D", "https://3d.iqdb.org/?url=%s"),
    SAUCENAO("SauceNAO", "https://saucenao.com/search.php?url=%s"),
    YANDEX("Yandex", "https://yandex.com/images/search?rpt=imageview&url=%s");

    fun buildSearchUrl(imageUrl: String): String {
        val encoded = URLEncoder.encode(imageUrl.trim(), Charsets.UTF_8.name())
        return template.replace("%s", encoded)
    }
}
