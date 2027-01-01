package io.github.daisukikaffuchino.hoshimi.tools

import java.net.URLEncoder

/**
 * Reverse image search URL builders covering 11 engines.
 */
enum class ImageSearchEngine(val displayName: String, private val template: String) {
    GOOGLE_LENS("Google Lens", "https://lens.google.com/uploadbyurl?url=%s"),
    BING("Bing 识图", "https://www.bing.com/images/search?view=detailv2&iss=sbi&form=SBIIRP&sbisrc=UrlPaste&q=imgurl:%s"),
    BAIDU("百度识图", "https://graph.baidu.com/details?isfromtusoupc=1&tn=pc&carousel=0&image=%s"),
    SO_360("360 识图", "https://st.so.com/r?img_url=%s"),
    TINEYE("TinEye", "https://tineye.com/search?url=%s"),
    IQDB("IQDB", "https://iqdb.org/?url=%s"),
    IQDB_3D("IQDB 3D", "https://3d.iqdb.org/?url=%s"),
    SAUCENAO("SauceNAO", "https://saucenao.com/search.php?url=%s"),
    ASCII2D("Ascii2D", "https://ascii2d.net/search/url/%s"),
    WHATANIME("WhatAnime (Trace.moe)", "https://trace.moe/?url=%s"),
    YANDEX("Yandex", "https://yandex.com/images/search?rpt=imageview&url=%s");

    fun buildSearchUrl(imageUrl: String): String {
        val encoded = URLEncoder.encode(imageUrl.trim(), Charsets.UTF_8.name())
        return template.replace("%s", encoded)
    }
}
